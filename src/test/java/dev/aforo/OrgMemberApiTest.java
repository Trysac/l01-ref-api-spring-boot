package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Json;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.port.AuditEntryRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Organizations and members: RN-11, role matrix, last owner, pagination, audit entries. */
class OrgMemberApiTest extends ApiTestSupport {

    @Autowired
    private AuditEntryRepository audit;

    @Test
    void foreignOrganizationsAreNotFound() {
        String ava = login("ava");
        assertThat(get(org(NORTHWIND), ava).json().path("slug").asText()).isEqualTo("northwind");
        JsonNode mine = get("/api/v1/orgs", ava).json();
        assertThat(mine.path("data")).hasSize(1);
        assertThat(mine.path("nextCursor").isNull()).isTrue();
        for (String path : List.of(org(ATENEO), org(ATENEO) + "/venues", org(ATENEO) + "/events",
                org(ATENEO) + "/members", org("00000000-0000-4000-8000-000000000000"))) {
            assertThat(get(path, ava).code()).as(path).isEqualTo("not-found");
        }
    }

    @Test
    void createOrganizationMakesTheCallerOwnerAndIsAudited() {
        String emma = login("emma");
        Reply created = post("/api/v1/orgs", emma, "{\"name\":\"Emma Studio\",\"slug\":\"emma-studio\",\"locale\":\"en\"}");
        assertThat(created.status()).isEqualTo(201);
        String id = created.json().path("id").asText();
        assertThat(created.header("Location")).isEqualTo(org(id));
        assertThat(created.json().path("createdAt").asText()).isEqualTo("2027-03-01T12:00:00Z");
        JsonNode me = get("/api/v1/me", emma).json();
        assertThat(me.path("memberships")).hasSize(4);
        assertThat(me.path("memberships").get(3).path("role").asText()).isEqualTo("owner");
        assertThat(post("/api/v1/orgs", emma, "{\"name\":\"Copycat\",\"slug\":\"northwind\"}").code())
                .isEqualTo("slug-taken");
        assertThat(post("/api/v1/orgs", emma, "{\"name\":\"Bad\",\"slug\":\"Bad Slug!\"}").code())
                .isEqualTo("validation-failed");
        List<AuditEntryEntity> entries = audit.findAll().stream()
                .filter(e -> e.getOrgId().equals(UUID.fromString(id))).toList();
        assertThat(entries).extracting(AuditEntryEntity::getAction).containsExactly("organization.create");
        assertThat(Json.parse(entries.get(0).getPatch()).toString()).contains("\"op\":\"add\"").contains("\"path\":\"\"");
    }

    @Test
    void membersFollowTheRoleMatrix() {
        String liam = login("liam");
        assertThat(get(org(NORTHWIND) + "/members/" + LIAM_ID, liam).json().path("role").asText()).isEqualTo("member");
        assertThat(get(org(NORTHWIND) + "/members/" + EMMA_ID, liam).code()).isEqualTo("forbidden");
        assertThat(get(org(NORTHWIND) + "/members", liam).code()).isEqualTo("forbidden");
        String noah = login("noah");
        assertThat(get(org(NORTHWIND) + "/members", noah).json().path("data")).hasSize(10);
        assertThat(post(org(NORTHWIND) + "/members", noah, "{\"email\":\"lucia@aforo.example\",\"role\":\"member\"}")
                .code()).isEqualTo("forbidden");
    }

    @Test
    void ownerManagesMembersAndTheLastOwnerIsKept() {
        String ava = login("ava");
        String invitation = post(org(NORTHWIND) + "/members", ava,
                "{\"email\":\"lucia@aforo.example\",\"role\":\"member\"}").json().path("id").asText();
        Reply added = post("/api/v1/me/invitations/" + invitation + "/accept", login("lucia"), null);
        assertThat(added.status()).isEqualTo(201);
        assertThat(added.header("Location")).isEqualTo(org(NORTHWIND) + "/members/" + LUCIA_ID);
        assertThat(added.json().path("version").asInt()).isEqualTo(1);
        String luciaEtag = added.header("ETag");
        assertThat(luciaEtag).matches("^\"[^\"]+\"$");
        assertThat(post(org(NORTHWIND) + "/members", ava, "{\"email\":\"lucia@aforo.example\",\"role\":\"staff\"}")
                .status()).isEqualTo(202);
        assertThat(post(org(NORTHWIND) + "/members", ava, "{\"email\":\"carmen@aforo.example\",\"role\":\"admin\"}")
                .code()).isEqualTo("validation-failed");
        assertThat(post(org(NORTHWIND) + "/members", ava, "{\"email\":\"ghost@aforo.example\",\"role\":\"member\"}")
                .status()).isEqualTo(202);

        String avaEtag = get(org(NORTHWIND) + "/members/" + AVA_ID, ava).header("ETag");
        assertThat(patch(org(NORTHWIND) + "/members/" + AVA_ID, ava, "{\"role\":\"staff\"}", "If-Match", avaEtag).code())
                .isEqualTo("last-owner");
        assertThat(delete(org(NORTHWIND) + "/members/" + AVA_ID, ava, "If-Match", avaEtag).code()).isEqualTo("last-owner");

        assertThat(patch(org(NORTHWIND) + "/members/" + LUCIA_ID, ava, "{\"role\":\"owner\"}").code())
                .isEqualTo("precondition-required");
        Reply promoted = patch(org(NORTHWIND) + "/members/" + LUCIA_ID, ava, "{\"role\":\"owner\"}", "If-Match", luciaEtag);
        assertThat(promoted.json().path("version").asInt()).isEqualTo(2);
        assertThat(delete(org(NORTHWIND) + "/members/" + LUCIA_ID, ava, "If-Match", luciaEtag).code())
                .isEqualTo("precondition-failed");
        assertThat(delete(org(NORTHWIND) + "/members/" + LUCIA_ID, ava, "If-Match", promoted.header("ETag")).status())
                .isEqualTo(204);
        assertThat(get(org(NORTHWIND) + "/members/" + LUCIA_ID, ava).code()).isEqualTo("not-found");
        assertThat(audit.findAll()).extracting(AuditEntryEntity::getAction)
                .containsExactlyInAnyOrder("invitation.create", "invitation.accept", "membership.create",
                        "invitation.create", "invitation.create", "membership.update", "membership.delete");
    }

    @Test
    void membersArePaginatedWithSignedCursors() {
        String noah = login("noah");
        JsonNode page1 = get(org(NORTHWIND) + "/members?limit=4", noah).json();
        assertThat(page1.path("data")).hasSize(4);
        String c1 = page1.path("nextCursor").asText();
        JsonNode page2 = get(org(NORTHWIND) + "/members?limit=4&cursor=" + c1, noah).json();
        assertThat(page2.path("data")).hasSize(4);
        assertThat(page2.path("data").get(0).path("userId")).isNotEqualTo(page1.path("data").get(0).path("userId"));
        JsonNode page3 = get(org(NORTHWIND) + "/members?limit=4&cursor=" + page2.path("nextCursor").asText(), noah).json();
        assertThat(page3.path("data")).hasSize(2);
        assertThat(page3.path("nextCursor").isNull()).isTrue();
        assertThat(get(org(NORTHWIND) + "/members", noah).json().path("data").get(0).path("userId"))
                .isEqualTo(page1.path("data").get(0).path("userId"));

        assertThat(get(org(NORTHWIND) + "/members?cursor=AAAA" + c1, noah).code()).isEqualTo("invalid-cursor");
        assertThat(get(org(NORTHWIND) + "/members?cursor=" + c1 + "x", noah).code()).isEqualTo("invalid-cursor");
        assertThat(get(org(NORTHWIND) + "/venues?cursor=" + c1, noah).code()).isEqualTo("invalid-cursor");
        for (String limit : List.of("0", "101", "ten")) {
            assertThat(get(org(NORTHWIND) + "/members?limit=" + limit, noah).code()).isEqualTo("malformed-request");
        }
    }
}
