package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** Audit trail (RN-12) and the calendar feed (RN-13). */
class AuditCalendarApiTest extends ApiTestSupport {

    private static final String AUDIT = org(NORTHWIND) + "/audit";

    @Test
    void auditIsNewestFirstFilteredAndOwnerOnly() {
        String ava = login("ava");
        assertThat(get(AUDIT, ava).json().path("data")).isEmpty();
        Reply booking = post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("emma"), "{\"seats\":1}",
                "Idempotency-Key", "0e000101-0000-4000-8000-000000000001",
                "traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        String bookingId = booking.json().path("id").asText();
        post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"Rooftop\",\"timezone\":\"America/Toronto\"}");
        JsonNode all = get(AUDIT, ava).json().path("data");
        assertThat(all).hasSize(2);
        assertThat(all.get(0).path("action").asText()).isEqualTo("venue.create");
        JsonNode entry = get(AUDIT + "?resourceType=booking&resourceId=" + bookingId, ava).json().path("data").get(0);
        assertThat(entry.path("action").asText()).isEqualTo("booking.create");
        assertThat(entry.path("actorId").asText()).isEqualTo(EMMA_ID);
        assertThat(entry.path("traceId").asText()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(entry.path("patch").get(0).path("value").path("id").asText()).isEqualTo(bookingId);
        JsonNode page = get(AUDIT + "?limit=1", ava).json();
        assertThat(get(AUDIT + "?cursor=" + page.path("nextCursor").asText(), ava).json().path("data")).hasSize(1);
        assertThat(get(AUDIT + "?resourceType=user", ava).code()).isEqualTo("malformed-request");
        assertThat(get(AUDIT + "?resourceId=x", ava).code()).isEqualTo("malformed-request");
        assertThat(get(AUDIT, login("noah")).code()).isEqualTo("forbidden");
    }

    @Test
    void promotionsAreAuditedWithANullActor() {
        String ava = login("ava");
        post(org(NORTHWIND) + "/bookings/a2367b3a-5910-5846-a94a-f418aa1ed578/cancel", ava, null,
                "traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        JsonNode promote = get(AUDIT + "?resourceType=booking&resourceId=9230f53c-16c1-5fce-a51e-a9afc93ae255", ava)
                .json().path("data").get(0);
        assertThat(promote.path("action").asText()).isEqualTo("booking.promote");
        assertThat(promote.path("actorId").isNull()).isTrue();
        assertThat(promote.path("traceId").asText()).isEqualTo("0af7651916cd43dd8448eb211c80319c");
    }

    @Test
    void calendarFeedNeedsAValidUnrevokedToken() {
        String ava = login("ava");
        Reply created = post(org(NORTHWIND) + "/calendar-tokens", ava, null);
        assertThat(created.status()).isEqualTo(201);
        String token = created.json().path("token").asText();
        String id = created.json().path("id").asText();
        assertThat(created.json().path("url").asText()).contains("calendar.ics").contains(NORTHWIND);
        Reply feed = get(org(NORTHWIND) + "/calendar.ics?token=" + token, null);
        assertThat(feed.status()).isEqualTo(200);
        assertThat(feed.header("Content-Type")).contains("text/calendar");
        assertThat(feed.body()).startsWith("BEGIN:VCALENDAR\r\n").contains("UID:" + EVENT_OPEN + "@aforo")
                .contains("DTSTART;TZID=America/Toronto:20270312T090000").doesNotContain(EVENT_DRAFT)
                .doesNotContain(EVENT_CANCELLED).endsWith("END:VCALENDAR\r\n");
        assertThat(get(org(NORTHWIND) + "/calendar.ics?token=" + token + "x", null).status()).isEqualTo(404);
        assertThat(get(org(NORTHWIND) + "/calendar.ics", null).status()).isEqualTo(404);
        assertThat(get(org(ATENEO) + "/calendar.ics?token=" + token, null).status()).isEqualTo(404);
        assertThat(delete(org(NORTHWIND) + "/calendar-tokens/" + id, login("noah")).code()).isEqualTo("forbidden");
        assertThat(delete(org(NORTHWIND) + "/calendar-tokens/" + id, ava).status()).isEqualTo(204);
        assertThat(get(org(NORTHWIND) + "/calendar.ics?token=" + token, null).status()).isEqualTo(404);
        assertThat(delete(org(NORTHWIND) + "/calendar-tokens/" + id, ava).status()).isEqualTo(404);
        assertThat(get(AUDIT + "?resourceType=calendar_token&resourceId=" + id, ava).json().path("data")).hasSize(2);
    }
}
