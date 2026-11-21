package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Rules changed or pinned by contract 1.1.0 (spec issues #7, #15, #16 and #18; #16 as corrected by the 2.0.0 erratum). */
class Spec11ApiTest extends ApiTestSupport {

    private static final String AUDIT = org(NORTHWIND) + "/audit";

    @Autowired
    private JdbcTemplate jdbc;

    private int auditCount(String ava) {
        return get(AUDIT + "?limit=100", ava).json().path("data").size();
    }

    private long outboxCount() {
        Long count = jdbc.queryForObject("select count(*) from aforo.outbox", Long.class);
        return count == null ? 0 : count;
    }

    /** #7: PATCH with the current values answers 200, keeps version and ETag, no audit, no webhook. */
    private void assertNoOp(String path, String ava, String body) {
        Reply current = get(path, ava);
        String etag = current.header("ETag");
        int audits = auditCount(ava);
        long outbox = outboxCount();
        Reply same = patch(path, ava, body, "If-Match", etag);
        assertThat(same.status()).as(same.body()).isEqualTo(200);
        assertThat(same.header("ETag")).isEqualTo(etag);
        assertThat(same.json().path("version")).isEqualTo(current.json().path("version"));
        assertThat(same.json()).isEqualTo(current.json());
        assertThat(get(path, ava).header("ETag")).isEqualTo(etag);
        assertThat(auditCount(ava)).isEqualTo(audits);
        assertThat(outboxCount()).isEqualTo(outbox);
        assertThat(patch(path, ava, body, "If-Match", etag).status()).isEqualTo(200);
    }

    @Test
    void patchThatChangesNothingIsANoOpForEventsVenuesAndMembers() {
        String ava = login("ava");
        String event = org(NORTHWIND) + "/events/" + EVENT_OPEN;
        String title = get(event, ava).json().path("title").asText();
        assertNoOp(event, ava, "{\"title\":\"" + title + "\"}");
        String venue = org(NORTHWIND) + "/venues/" + VENUE_HALL;
        String name = get(venue, ava).json().path("name").asText();
        assertNoOp(venue, ava, "{\"name\":\"" + name + "\"}");
        String member = org(NORTHWIND) + "/members/" + LIAM_ID;
        String role = get(member, ava).json().path("role").asText();
        assertNoOp(member, ava, "{\"role\":\"" + role + "\"}");
    }

    @Test
    void aRealChangeStillBumpsTheVersionAndIsAudited() {
        String ava = login("ava");
        String event = org(NORTHWIND) + "/events/" + EVENT_OPEN;
        Reply current = get(event, ava);
        int audits = auditCount(ava);
        Reply changed = patch(event, ava, "{\"title\":\"Renamed\"}", "If-Match", current.header("ETag"));
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.header("ETag")).isNotEqualTo(current.header("ETag"));
        assertThat(changed.json().path("version").asInt()).isEqualTo(current.json().path("version").asInt() + 1);
        assertThat(auditCount(ava)).isEqualTo(audits + 1);
    }

    @Test
    void calendarFeedWritesUtcTimesWithoutTimeZones() {
        String ava = login("ava");
        String token = post(org(NORTHWIND) + "/calendar-tokens", ava, null).json().path("token").asText();
        String feed = get(org(NORTHWIND) + "/calendar.ics?token=" + token, null).body();
        // 2027-03-12 09:00 in America/Toronto is EST (-05:00): DST starts on 2027-03-14.
        assertThat(feed).contains("\r\nDTSTART:20270312T140000Z\r\n").doesNotContain("TZID")
                .doesNotContain("VTIMEZONE").containsPattern("\r\nDTEND:\\d{8}T\\d{6}Z\r\n");
    }

    @Test
    void revokingARevokedTokenIsIdempotentAndUnknownTokensAre404() {
        String ava = login("ava");
        String id = post(org(NORTHWIND) + "/calendar-tokens", ava, null).json().path("id").asText();
        String tokens = org(NORTHWIND) + "/calendar-tokens/";
        assertThat(delete(tokens + id, ava).status()).isEqualTo(204);
        assertThat(delete(tokens + id, ava).status()).isEqualTo(204);
        JsonNode audit = get(AUDIT + "?resourceType=calendar_token&resourceId=" + id, ava).json().path("data");
        assertThat(audit).hasSize(2);
        assertThat(audit.get(0).path("action").asText()).isEqualTo("calendar_token.revoke");
        assertThat(delete(tokens + "00000000-0000-4000-8000-000000000113", ava).code()).isEqualTo("not-found");
        assertThat(delete(org(ATENEO) + "/calendar-tokens/" + id, login("ava")).status()).isEqualTo(404);
        assertThat(delete(tokens + id, login("noah")).code()).isEqualTo("forbidden");
    }

    /** Spec 2.0.0 erratum to RN-13 (#16): tokens belong to the organization, not to the owner who made them. */
    @Test
    void anotherOwnerOfTheOrganizationRevokesTheToken() {
        String ava = login("ava");
        JsonNode created = post(org(NORTHWIND) + "/calendar-tokens", ava, null).json();
        String member = org(NORTHWIND) + "/members/" + LIAM_ID;
        Reply promoted = patch(member, ava, "{\"role\":\"owner\"}", "If-Match", get(member, ava).header("ETag"));
        assertThat(promoted.status()).as(promoted.body()).isEqualTo(200);
        String liam = login("liam");
        String path = org(NORTHWIND) + "/calendar-tokens/" + created.path("id").asText();
        assertThat(delete(path, liam).status()).isEqualTo(204);
        assertThat(get(org(NORTHWIND) + "/calendar.ics?token=" + created.path("token").asText(), null).status())
                .isEqualTo(404);
        assertThat(delete(path, ava).status()).isEqualTo(204);
        JsonNode audit = get(AUDIT + "?resourceType=calendar_token&resourceId=" + created.path("id").asText(), ava)
                .json().path("data");
        assertThat(audit).hasSize(2);
        assertThat(audit.get(0).path("action").asText()).isEqualTo("calendar_token.revoke");
        assertThat(audit.get(0).path("actorId").asText()).isEqualTo(LIAM_ID);
        assertThat(delete(org(ATENEO) + "/calendar-tokens/" + created.path("id").asText(), login("lucia")).code())
                .isEqualTo("not-found");
    }

    @Test
    void aReplayKeepsTheRecordedContentLanguage() {
        String emma = login("emma");
        String path = org(NORTHWIND) + "/events/" + EVENT_FULL + "/bookings";
        String key = "0e000044-0000-4000-8000-000000000001";
        Reply first = post(path, emma, "{\"seats\":1}", "Idempotency-Key", key, "Accept-Language", "es");
        assertThat(first.status()).isEqualTo(409);
        assertThat(first.header("Content-Language")).isEqualTo("es");
        Reply replay = post(path, emma, "{\"seats\":1}", "Idempotency-Key", key, "Accept-Language", "en");
        assertThat(replay.status()).isEqualTo(409);
        assertThat(replay.header("Idempotency-Replayed")).isEqualTo("true");
        assertThat(replay.header("Content-Language")).isEqualTo("es");
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(replay.json().path("title").asText()).isEqualTo("El evento está lleno");
    }

    @Test
    void acceptLanguageIsRankedByQuality() {
        String emma = login("emma");
        String path = org(NORTHWIND) + "/events/" + EVENT_FULL + "/bookings";
        assertThat(post(path, emma, "{\"seats\":1}", "Idempotency-Key", "0e000122-0000-4000-8000-000000000001",
                "Accept-Language", "en;q=0.5, es;q=0.9").header("Content-Language")).isEqualTo("es");
        assertThat(post(path, emma, "{\"seats\":1}", "Idempotency-Key", "0e000122-0000-4000-8000-000000000002",
                "Accept-Language", "en;q=0.8, es;q=0.8").header("Content-Language")).isEqualTo("en");
        assertThat(post(path, emma, "{\"seats\":1}", "Idempotency-Key", "0e000122-0000-4000-8000-000000000003",
                "Accept-Language", "es;q=0, en;q=0.1").header("Content-Language")).isEqualTo("en");
    }
}
