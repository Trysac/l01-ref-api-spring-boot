package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.ApiException;
import dev.aforo.application.Caller;
import dev.aforo.application.Json;
import dev.aforo.application.InvitationService;
import dev.aforo.application.Payload;
import dev.aforo.application.ProblemCode;
import dev.aforo.application.model.AuditEntryEntity;
import dev.aforo.application.port.AuditEntryRepository;
import dev.aforo.application.port.SchemaValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Review fixes observable over HTTP or through the services (2026-11-21 reviews). */
class ReviewFixesApiTest extends ApiTestSupport {

    @Autowired
    private AuditEntryRepository audit;

    @Autowired
    private InvitationService invitations;

    @Autowired
    private SchemaValidator schemas;

    @Test
    void cascadeAuditsTheWaitlistPositionsHeldBeforeTheChange() {
        String ava = login("ava");
        String ev = post(org(NORTHWIND) + "/events", ava, "{\"venueId\":\"" + VENUE_HALL + "\",\"title\":\"m4\","
                + "\"start\":\"2027-03-15T10:00:00Z\",\"end\":\"2027-03-15T11:00:00Z\",\"capacity\":3,"
                + "\"waitlistEnabled\":true}").json().path("id").asText();
        post(org(NORTHWIND) + "/events/" + ev + "/publish", ava, null);
        String[] users = {"ava", "emma", "liam", "sofia"};
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < users.length; i++) {
            ids.add(post(org(NORTHWIND) + "/events/" + ev + "/bookings", login(users[i]), "{\"seats\":1}",
                    "Idempotency-Key", "0e000301-0000-4000-8000-00000000000" + i).json().path("id").asText());
        }
        assertThat(post(org(NORTHWIND) + "/events/" + ev + "/bookings", login("noah"), "{\"seats\":1}",
                "Idempotency-Key", "0e000301-0000-4000-8000-000000000009").json().path("waitlistPosition").asInt())
                .isEqualTo(2);
        post(org(NORTHWIND) + "/events/" + ev + "/cancel", ava, null);
        AuditEntryEntity sofia = audit.findAll().stream()
                .filter(a -> a.getAction().equals("booking.cancel"))
                .filter(a -> Json.parse(a.getBefore()).path("waitlistPosition").asInt() == 2)
                .findFirst().orElseThrow(() -> new AssertionError("no booking.cancel with before position 2"));
        assertThat(Json.parse(sofia.getAfter()).path("waitlistPosition").isNull()).isTrue();
    }

    @Test
    void concurrentInvitesOfOneEmailShareOnePendingInvitation() throws Exception {
        Caller ava = new Caller(UUID.fromString(AVA_ID), "0".repeat(32));
        List<String> outcomes = race(8, () -> invitations.invite(ava, NORTHWIND, Payload.of(
                "{\"email\":\"lucia@aforo.example\",\"role\":\"member\"}".getBytes(), schemas)).id().toString());
        assertThat(outcomes).hasSize(8).containsOnly(outcomes.get(0));
        assertThat(audit.findAll()).extracting(AuditEntryEntity::getAction).containsOnlyOnce("invitation.create");
    }

    @Test
    void concurrentAcceptsOfOneInvitationCreateOneMembership() throws Exception {
        Caller ava = new Caller(UUID.fromString(AVA_ID), "0".repeat(32));
        UUID id = invitations.invite(ava, NORTHWIND, Payload.of(
                "{\"email\":\"lucia@aforo.example\",\"role\":\"member\"}".getBytes(), schemas)).id();
        Caller lucia = new Caller(UUID.fromString(LUCIA_ID), "1".repeat(32));
        List<String> outcomes = race(8, () -> {
            try {
                invitations.accept(lucia, id.toString());
                return "created";
            } catch (ApiException e) {
                return e.problem().code();
            }
        });
        assertThat(outcomes).isSubsetOf("created", ProblemCode.NOT_FOUND.code(), ProblemCode.MEMBER_EXISTS.code());
        assertThat(outcomes.stream().filter("created"::equals)).hasSize(1);
        assertThat(audit.findAll()).extracting(AuditEntryEntity::getAction).containsOnlyOnce("invitation.accept")
                .containsOnlyOnce("membership.create");
    }

    private static List<String> race(int n, java.util.concurrent.Callable<String> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < n; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> f : results) {
                outcomes.add(f.get());
            }
            return outcomes;
        }
    }

    @Test
    void secretsShownOnceAreNotCacheable() {
        String ava = login("ava");
        Reply hook = post(org(NORTHWIND) + "/webhooks", ava,
                "{\"url\":\"http://127.0.0.1:20190/x\",\"events\":[\"booking.confirmed\"]}");
        assertThat(hook.header("Cache-Control")).isEqualTo("no-store");
        assertThat(hook.header("ETag")).isNotBlank();
        Reply token = post(org(NORTHWIND) + "/calendar-tokens", ava, null);
        assertThat(token.header("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void readinessReportsVersionAndMigrations() {
        JsonNode checks = get("/readyz", null).json().path("checks");
        assertThat(checks.path("migrations").asText()).isEqualTo("ok");
        assertThat(checks.path("schemaVersion").asText()).isEqualTo("5");
        assertThat(checks.path("version").asText()).isEqualTo("1.1.0");
    }
}
