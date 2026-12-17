package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Json;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.port.AuditEntryRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Contract 2.0.0: uniform invitations (RN-15, spec issue #3). */
class Spec20ApiTest extends ApiTestSupport {

    private static final String MEMBERS = org(NORTHWIND) + "/members";
    private static final String INVITATIONS = org(NORTHWIND) + "/invitations";
    private static final String MINE = "/api/v1/me/invitations";
    private static final List<String> FIELDS = List.of("id", "orgId", "email", "role", "status", "createdAt",
            "expiresAt");

    @Autowired
    private AuditEntryRepository audit;

    @Autowired
    private JdbcTemplate jdbc;

    private static String invite(String email, String role) {
        return "{\"email\":\"" + email + "\",\"role\":\"" + role + "\"}";
    }

    private static List<String> fields(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private List<AuditEntryEntity> audits(String action) {
        return audit.findAll().stream().filter(a -> a.getAction().equals(action)).toList();
    }

    @Test
    void addMemberAnswersTheSameInvitationShapeForKnownUnknownAndMemberEmails() {
        String ava = login("ava");
        List<String> headerSets = new ArrayList<>();
        for (String email : List.of("Lucia@Aforo.Example", "ghost-20@aforo.example", "emma@aforo.example")) {
            Reply reply = post(MEMBERS, ava, invite(email, "member"));
            assertThat(reply.status()).as(email + " " + reply.body()).isEqualTo(202);
            JsonNode body = reply.json();
            assertThat(fields(body)).containsExactlyInAnyOrderElementsOf(FIELDS);
            assertThat(body.path("email").asText()).isEqualTo(email.toLowerCase(java.util.Locale.ROOT));
            assertThat(body.path("orgId").asText()).isEqualTo(NORTHWIND);
            assertThat(body.path("role").asText()).isEqualTo("member");
            assertThat(body.path("status").asText()).isEqualTo("pending");
            assertThat(body.path("createdAt").asText()).isEqualTo("2027-03-01T12:00:00Z");
            assertThat(body.path("expiresAt").asText()).isEqualTo("2027-03-08T12:00:00Z");
            assertThat(reply.header("Location")).isEqualTo(INVITATIONS + "/" + body.path("id").asText());
            assertThat(reply.header("ETag")).isNull();
            List<String> names = new ArrayList<>(reply.response().getHeaderNames());
            names.sort(String::compareTo);
            headerSets.add(String.join(",", names));
        }
        assertThat(headerSets).containsOnly(headerSets.get(0));
        assertThat(get(MEMBERS + "/" + LUCIA_ID, ava).code()).isEqualTo("not-found");
        assertThat(audits("membership.create")).isEmpty();
        List<AuditEntryEntity> created = audits("invitation.create");
        assertThat(created).hasSize(3);
        assertThat(created).allSatisfy(a -> {
            assertThat(a.getActorId()).isEqualTo(UUID.fromString(AVA_ID));
            assertThat(a.getResourceType()).isEqualTo("invitation");
        });
    }

    @Test
    void aRepeatWhilePendingReturnsTheSameInvitationUnchangedAndUnaudited() {
        String ava = login("ava");
        JsonNode first = post(MEMBERS, ava, invite("lucia@aforo.example", "member")).json();
        Reply again = post(MEMBERS, ava, invite("LUCIA@aforo.example", "staff"));
        assertThat(again.status()).isEqualTo(202);
        assertThat(again.json()).isEqualTo(first);
        assertThat(audits("invitation.create")).hasSize(1);
        assertThat(get(INVITATIONS, ava).json().path("data")).hasSize(1);
    }

    @Test
    void shapeValidationAndPrecedenceAreUnchanged() {
        String ava = login("ava");
        assertThat(post(MEMBERS, ava, invite("lucia@aforo.example", "admin")).code()).isEqualTo("validation-failed");
        assertThat(post(MEMBERS, ava, invite("not-an-email", "member")).code()).isEqualTo("validation-failed");
        assertThat(post(MEMBERS, ava, "{\"email\":").code()).isEqualTo("malformed-request");
        assertThat(post(MEMBERS, login("noah"), invite("lucia@aforo.example", "member")).code())
                .isEqualTo("forbidden");
        assertThat(post(org(ATENEO) + "/members", ava, invite("x@aforo.example", "member")).code())
                .isEqualTo("not-found");
        assertThat(audits("invitation.create")).isEmpty();
    }

    @Test
    void theInvitePolicyAllowsTwentyRequestsPerTenMinutesWhateverTheOutcome() {
        String ava = login("ava");
        for (int i = 0; i < 10; i++) {
            Reply reply = post(MEMBERS, ava, invite("diego@aforo.example", "member"));
            assertThat(reply.status()).isEqualTo(202);
            assertThat(reply.header("RateLimit-Policy")).isEqualTo("\"user\";q=120;w=60, \"invite\";q=20;w=600");
            assertThat(reply.header("RateLimit")).matches("\"user\";r=\\d+;t=\\d+, \"invite\";r=" + (19 - i)
                    + ";t=\\d+");
        }
        for (int i = 0; i < 8; i++) {
            assertThat(post(MEMBERS, ava, invite("nobody-20@aforo.example", "member")).status()).isEqualTo(202);
        }
        assertThat(post(MEMBERS, ava, invite("nobody-20@aforo.example", "admin")).status()).isEqualTo(422);
        assertThat(post(org(ATENEO) + "/members", ava, invite("x@aforo.example", "member")).status())
                .isEqualTo(404);
        Reply limited = post(MEMBERS, ava, invite("another-20@aforo.example", "member"));
        assertThat(limited.code()).isEqualTo("rate-limited");
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.header("Retry-After")).matches("\\d+");
        assertThat(get(INVITATIONS, ava).status()).isEqualTo(200);
        assertThat(get(INVITATIONS, ava).header("RateLimit-Policy")).isEqualTo("\"user\";q=120;w=60");
        assertThat(call(org.springframework.http.HttpMethod.POST, "/__test__/reset", null, null).status())
                .isEqualTo(204);
        assertThat(post(MEMBERS, login("ava"), invite("another-20@aforo.example", "member")).status())
                .isEqualTo(202);
    }

    @Test
    void theOwnerListsInvitationsNewestFirstAndFiltersByWireStatus() {
        String ava = login("ava");
        String a = post(MEMBERS, ava, invite("a-20@aforo.example", "member")).json().path("id").asText();
        String b = post(MEMBERS, ava, invite("b-20@aforo.example", "staff")).json().path("id").asText();
        String c = post(MEMBERS, ava, invite("c-20@aforo.example", "member")).json().path("id").asText();
        assertThat(delete(INVITATIONS + "/" + b, ava).status()).isEqualTo(204);
        JsonNode page1 = get(INVITATIONS + "?limit=2", ava).json();
        assertThat(page1.path("data")).extracting(n -> n.path("id").asText()).containsExactly(c, b);
        JsonNode page2 = get(INVITATIONS + "?limit=2&cursor=" + page1.path("nextCursor").asText(), ava).json();
        assertThat(page2.path("data")).extracting(n -> n.path("id").asText()).containsExactly(a);
        assertThat(page2.path("nextCursor").isNull()).isTrue();
        assertThat(get(INVITATIONS + "?status=revoked", ava).json().path("data"))
                .extracting(n -> n.path("id").asText()).containsExactly(b);
        assertThat(get(INVITATIONS + "?status=pending", ava).json().path("data"))
                .extracting(n -> n.path("id").asText()).containsExactly(c, a);
        assertThat(fields(get(INVITATIONS, ava).json().path("data").get(0))).containsExactlyInAnyOrderElementsOf(FIELDS);
        assertThat(get(INVITATIONS + "?status=bogus", ava).code()).isEqualTo("malformed-request");
        assertThat(get(INVITATIONS + "?cursor=" + page1.path("nextCursor").asText() + "x", ava).code())
                .isEqualTo("invalid-cursor");
        assertThat(get(INVITATIONS, login("noah")).code()).isEqualTo("forbidden");
        assertThat(get(org(ATENEO) + "/invitations", ava).code()).isEqualTo("not-found");
    }

    @Test
    void revokingIsIdempotentAndAnAcceptedInvitationCannotBeRevoked() {
        String ava = login("ava");
        String id = post(MEMBERS, ava, invite("lucia@aforo.example", "member")).json().path("id").asText();
        assertThat(delete(INVITATIONS + "/" + id, login("noah")).code()).isEqualTo("forbidden");
        assertThat(delete(INVITATIONS + "/" + id, ava).status()).isEqualTo(204);
        assertThat(delete(INVITATIONS + "/" + id, ava).status()).isEqualTo(204);
        assertThat(audits("invitation.revoke")).hasSize(1);
        assertThat(Json.parse(audits("invitation.revoke").get(0).getPatch()).toString()).contains("\"path\":\"/status\"")
                .contains("\"revoked\"");
        String lucia = login("lucia");
        assertThat(post(MINE + "/" + id + "/accept", lucia, null).code()).isEqualTo("not-found");
        assertThat(delete(INVITATIONS + "/00000000-0000-4000-8000-000000000020", ava).code()).isEqualTo("not-found");
        assertThat(delete(INVITATIONS + "/not-a-uuid", ava).code()).isEqualTo("not-found");
        String ateneo = post(org(ATENEO) + "/members", lucia, invite("ava@aforo.example", "member")).json()
                .path("id").asText();
        assertThat(delete(INVITATIONS + "/" + ateneo, ava).code()).isEqualTo("not-found");

        String renewed = post(MEMBERS, ava, invite("lucia@aforo.example", "staff")).json().path("id").asText();
        assertThat(renewed).isNotEqualTo(id);
        assertThat(post(MINE + "/" + renewed + "/accept", lucia, null).status()).isEqualTo(201);
        assertThat(delete(INVITATIONS + "/" + renewed, ava).code()).isEqualTo("invalid-transition");
        assertThat(get(INVITATIONS + "?status=accepted", ava).json().path("data"))
                .extracting(n -> n.path("id").asText()).containsExactly(renewed);
    }

    @Test
    void theInviteeListsAndAcceptsAndNobodyElseCan() {
        String ava = login("ava");
        String id = post(MEMBERS, ava, invite("LUCIA@aforo.example", "staff")).json().path("id").asText();
        String emma = login("emma");
        assertThat(get(MINE, emma).json().path("data")).isEmpty();
        assertThat(post(MINE + "/" + id + "/accept", emma, null).code()).isEqualTo("not-found");
        assertThat(post(MINE + "/00000000-0000-4000-8000-000000000021/accept", emma, null).code())
                .isEqualTo("not-found");

        String lucia = login("lucia");
        JsonNode mine = get(MINE, lucia).json();
        assertThat(mine.path("data")).hasSize(1);
        assertThat(mine.path("nextCursor").isNull()).isTrue();
        JsonNode item = mine.path("data").get(0);
        assertThat(item.path("id").asText()).isEqualTo(id);
        assertThat(item.path("orgName").asText()).isEqualTo("Northwind Learning");
        assertThat(fields(item)).containsExactlyInAnyOrderElementsOf(
                List.of("id", "orgId", "orgName", "email", "role", "status", "createdAt", "expiresAt"));

        Reply accepted = post(MINE + "/" + id + "/accept", lucia, null);
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(201);
        assertThat(accepted.header("Location")).isEqualTo(MEMBERS + "/" + LUCIA_ID);
        assertThat(accepted.header("ETag")).matches("^\"[^\"]+\"$");
        assertThat(accepted.json().path("role").asText()).isEqualTo("staff");
        assertThat(accepted.json().path("userId").asText()).isEqualTo(LUCIA_ID);
        assertThat(accepted.json().path("version").asInt()).isEqualTo(1);
        assertThat(get(MEMBERS + "/" + LUCIA_ID, ava).json().path("role").asText()).isEqualTo("staff");
        assertThat(post(MINE + "/" + id + "/accept", lucia, null).code()).isEqualTo("not-found");
        assertThat(get(MINE, lucia).json().path("data")).isEmpty();
        assertThat(get(INVITATIONS, ava).json().path("data").get(0).path("status").asText()).isEqualTo("accepted");
        for (String action : List.of("invitation.accept", "membership.create")) {
            assertThat(audits(action)).singleElement().satisfies(a -> {
                assertThat(a.getActorId()).isEqualTo(UUID.fromString(LUCIA_ID));
                assertThat(a.getOrgId()).isEqualTo(UUID.fromString(NORTHWIND));
            });
        }
        assertThat(get(org(NORTHWIND) + "/audit?resourceType=membership&resourceId=" + LUCIA_ID, ava).json()
                .path("data").get(0).path("action").asText()).isEqualTo("membership.create");
    }

    @Test
    void aMemberAcceptingGetsMemberExistsAndAUserRegisteredLaterCanAccept() {
        String ava = login("ava");
        String forEmma = post(MEMBERS, ava, invite("emma@aforo.example", "staff")).json().path("id").asText();
        assertThat(post(MINE + "/" + forEmma + "/accept", login("emma"), null).code()).isEqualTo("member-exists");
        assertThat(get(MEMBERS + "/" + EMMA_ID, ava).json().path("role").asText()).isEqualTo("member");

        String later = post(MEMBERS, ava, invite("later-20@aforo.example", "member")).json().path("id").asText();
        Reply registered = post("/api/v1/auth/register", null, "{\"email\":\"Later-20@aforo.example\","
                + "\"password\":\"" + PASSWORD + "\",\"displayName\":\"Later\"}");
        assertThat(registered.status()).as(registered.body()).isEqualTo(201);
        String token = post("/api/v1/auth/login", null, "{\"email\":\"later-20@aforo.example\",\"password\":\""
                + PASSWORD + "\"}").json().path("accessToken").asText();
        assertThat(get(MINE, token).json().path("data")).hasSize(1);
        assertThat(post(MINE + "/" + later + "/accept", token, null).status()).isEqualTo(201);
    }

    @Test
    void anExpiredInvitationIsShownExpiredCannotBeAcceptedAndIsRenewedByANewInvite() {
        String ava = login("ava");
        String id = post(MEMBERS, ava, invite("lucia@aforo.example", "member")).json().path("id").asText();
        jdbc.update("update aforo.invitations set expires_at = timestamp with time zone '2027-03-01 12:00:00+00'"
                + " where id = ?", UUID.fromString(id));
        assertThat(get(INVITATIONS + "?status=expired", ava).json().path("data").get(0).path("status").asText())
                .isEqualTo("expired");
        assertThat(get(INVITATIONS + "?status=pending", ava).json().path("data")).isEmpty();
        String lucia = login("lucia");
        assertThat(get(MINE, lucia).json().path("data")).isEmpty();
        assertThat(post(MINE + "/" + id + "/accept", lucia, null).code()).isEqualTo("not-found");
        assertThat(delete(INVITATIONS + "/" + id, ava).status()).isEqualTo(204);
        assertThat(audits("invitation.revoke")).isEmpty();
        String renewed = post(MEMBERS, ava, invite("lucia@aforo.example", "member")).json().path("id").asText();
        assertThat(renewed).isNotEqualTo(id);
        assertThat(audits("invitation.create")).hasSize(2);
    }

    @Test
    void resetClearsInvitationsAndTestUsersStillGetMemberships() {
        String ava = login("ava");
        post(MEMBERS, ava, invite("lucia@aforo.example", "member"));
        assertThat(call(org.springframework.http.HttpMethod.POST, "/__test__/reset", null, null).status())
                .isEqualTo(204);
        String again = login("ava");
        assertThat(get(INVITATIONS, again).json().path("data")).isEmpty();
        Reply users = post("/__test__/users", null, "{\"orgId\":\"" + NORTHWIND + "\",\"count\":1,"
                + "\"emailPrefix\":\"inv20\"}");
        assertThat(users.status()).isEqualTo(201);
        String userId = users.json().path("users").get(0).path("id").asText();
        assertThat(get(MEMBERS + "/" + userId, again).json().path("role").asText()).isEqualTo("member");
    }
}
