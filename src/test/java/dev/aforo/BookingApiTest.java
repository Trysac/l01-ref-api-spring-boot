package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** Bookings: RN-01..RN-08 through HTTP. */
class BookingApiTest extends ApiTestSupport {

    private static final String EVENTS = org(NORTHWIND) + "/events";
    private static final String BOOKINGS = org(NORTHWIND) + "/bookings";
    private static final String EVENT_WAITLIST = "088ea97d-5e69-5d85-84ee-8638fce45e52";
    private static final String OLIVIA_WAITLISTED = "9230f53c-16c1-5fce-a51e-a9afc93ae255";
    private static final String SANTIAGO_WAITLISTED = "0dc57941-b19b-5dd4-a4a3-f5c4d02e90f1";
    private static final String VALENTINA_IN_WAITLIST_EVENT = "78caa7a5-a5b4-5db2-a776-cf29d7fd7017";
    private static final String AVA_IN_WAITLIST_EVENT = "091bb284-5c74-5f12-b637-dcf1c9805bd1";
    private static final String LIAM_IN_OPEN = "274fe5d6-34a9-5ace-9042-0891535c17ce";
    private static final String OLIVIA_IN_OPEN = "fa68e7d0-9fcd-51b4-8328-a3af8638c6a8";
    private static final String NOAH_IN_FULL = "f0fa1bab-3087-5cff-a228-799c4e5177e1";

    private Reply book(String token, String event, int seats, String key) {
        return post(EVENTS + "/" + event + "/bookings", token, "{\"seats\":" + seats + "}", "Idempotency-Key", key);
    }

    private String ownEvent(String ava, String start, String end, int capacity, boolean waitlist, int window) {
        Reply created = post(EVENTS, ava, "{\"venueId\":\"" + VENUE_HALL + "\",\"title\":\"Own\",\"start\":\"" + start
                + "\",\"end\":\"" + end + "\",\"capacity\":" + capacity + ",\"waitlistEnabled\":" + waitlist
                + ",\"cancellationWindowMinutes\":" + window + "}");
        String id = created.json().path("id").asText();
        assertThat(post(EVENTS + "/" + id + "/publish", ava, null).status()).isEqualTo(200);
        return id;
    }

    @Test
    void confirmedThenWaitlistedThenFull() {
        String ava = login("ava");
        String ev = ownEvent(ava, "2027-03-15T10:00:00Z", "2027-03-15T11:00:00Z", 3, true, 120);
        Reply first = book(ava, ev, 2, "0e000001-0000-4000-8000-000000000001");
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.header("Location")).isEqualTo(BOOKINGS + "/" + first.json().path("id").asText());
        assertThat(first.json().path("status").asText()).isEqualTo("confirmed");
        assertThat(first.json().path("waitlistPosition").isNull()).isTrue();
        Reply waitlisted = book(login("emma"), ev, 2, "0e000001-0000-4000-8000-000000000002");
        assertThat(waitlisted.json().path("status").asText()).isEqualTo("waitlisted");
        assertThat(waitlisted.json().path("waitlistPosition").asInt()).isEqualTo(1);
        assertThat(book(login("sofia"), ev, 1, "0e000001-0000-4000-8000-000000000003").json().path("status").asText())
                .isEqualTo("confirmed");
        assertThat(book(login("noah"), ev, 1, "0e000001-0000-4000-8000-000000000004").code()).isEqualTo("event-full");
        JsonNode availability = get(EVENTS + "/" + ev + "/availability", ava).json();
        assertThat(availability.path("seatsTaken").asInt()).isEqualTo(3);
        assertThat(availability.path("waitlistTaken").asInt()).isEqualTo(2);
    }

    @Test
    void rn01And02() {
        assertThat(book(login("liam"), EVENT_DRAFT, 1, "0e000002-0000-4000-8000-000000000001").code())
                .isEqualTo("not-found");
        String noah = login("noah");
        assertThat(book(noah, EVENT_DRAFT, 1, "0e000002-0000-4000-8000-000000000002").code())
                .isEqualTo("event-not-bookable");
        assertThat(book(noah, EVENT_FINISHED, 1, "0e000002-0000-4000-8000-000000000003").code())
                .isEqualTo("event-not-bookable");
        assertThat(book(login("liam"), EVENT_OPEN, 1, "0e000002-0000-4000-8000-000000000004").code())
                .isEqualTo("booking-exists");
        assertThat(book(login("ava"), EVENT_OPEN, 1, "0e000002-0000-4000-8000-000000000005").status()).isEqualTo(201);
    }

    @Test
    void idempotencyReplaysRecordsAndRejects() {
        String emma = login("emma");
        String path = EVENTS + "/" + EVENT_OPEN + "/bookings";
        Reply first = post(path, emma, "{\"seats\": 2}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000001");
        Reply replay = post(path, emma, "{  \"seats\" :2 }", "Idempotency-Key", "0e000003-0000-4000-8000-000000000001");
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.header("Idempotency-Replayed")).isEqualTo("true");
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(replay.header("Location")).isEqualTo(first.header("Location"));
        assertThat(post(path, emma, "{\"seats\": 3}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000001").code())
                .isEqualTo("idempotency-mismatch");
        assertThat(post(path, emma, "{\"seats\": 1}").code()).isEqualTo("idempotency-key-required");
        assertThat(post(path, emma, "{\"seats\": 9}", "Idempotency-Key", "nope").code())
                .isEqualTo("idempotency-key-required");
        assertThat(get(EVENTS + "/" + EVENT_OPEN + "/availability", emma).json().path("seatsTaken").asInt()).isEqualTo(14);

        String full = EVENTS + "/" + EVENT_FULL + "/bookings";
        Reply rejected = post(full, emma, "{\"seats\":1}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000002");
        assertThat(rejected.code()).isEqualTo("event-full");
        assertThat(post(BOOKINGS + "/" + NOAH_IN_FULL + "/cancel", login("ava"), null).status()).isEqualTo(200);
        Reply replayed = post(full, emma, "{\"seats\":1}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000002");
        assertThat(replayed.status()).isEqualTo(409);
        assertThat(replayed.header("Idempotency-Replayed")).isEqualTo("true");
        assertThat(replayed.header("Content-Type")).contains("application/problem+json");
        assertThat(post(full, emma, "{\"seats\":9}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000003").code())
                .isEqualTo("validation-failed");
        assertThat(post(full, emma, "{\"seats\":1}", "Idempotency-Key", "0e000003-0000-4000-8000-000000000003")
                .status()).isEqualTo(201);
    }

    @Test
    void readsFollowOwnership() {
        String liam = login("liam");
        assertThat(get(BOOKINGS + "/" + LIAM_IN_OPEN, liam).json().path("userId").asText()).isEqualTo(LIAM_ID);
        assertThat(get(BOOKINGS + "/" + OLIVIA_IN_OPEN, liam).code()).isEqualTo("not-found");
        assertThat(get(EVENTS + "/" + EVENT_OPEN + "/bookings", liam).code()).isEqualTo("forbidden");
        String noah = login("noah");
        assertThat(get(BOOKINGS + "/" + OLIVIA_IN_OPEN, noah).status()).isEqualTo(200);
        JsonNode waitlist = get(EVENTS + "/" + EVENT_WAITLIST + "/bookings?status=waitlisted", noah).json().path("data");
        assertThat(waitlist).hasSize(2);
        assertThat(waitlist.get(0).path("id").asText()).isEqualTo(OLIVIA_WAITLISTED);
        assertThat(waitlist.get(1).path("waitlistPosition").asInt()).isEqualTo(2);
        assertThat(get(EVENTS + "/" + EVENT_OPEN + "/bookings?status=nope", noah).code()).isEqualTo("malformed-request");
    }

    @Test
    void listsPageWithCursors() {
        String noah = login("noah");
        String path = EVENTS + "/" + EVENT_OPEN + "/bookings";
        JsonNode all = get(path + "?limit=100", noah).json().path("data");
        JsonNode first = get(path + "?limit=3", noah).json();
        JsonNode second = get(path + "?limit=100&cursor=" + first.path("nextCursor").asText(), noah).json();
        assertThat(first.path("data").size() + second.path("data").size()).isEqualTo(all.size());
        assertThat(second.path("data").get(0).path("id")).isEqualTo(all.get(3).path("id"));
        String liam = login("liam");
        JsonNode mine = get(org(NORTHWIND) + "/me/bookings?limit=1", liam).json();
        assertThat(mine.path("data")).hasSize(1);
        JsonNode rest = get(org(NORTHWIND) + "/me/bookings?limit=100&cursor=" + mine.path("nextCursor").asText(), liam)
                .json().path("data");
        assertThat(rest).isNotEmpty().allSatisfy(b -> assertThat(b.path("userId").asText()).isEqualTo(LIAM_ID));
        assertThat(rest.get(0).path("createdAt").asText())
                .isLessThanOrEqualTo(mine.path("data").get(0).path("createdAt").asText());
        assertThat(get(org(NORTHWIND) + "/me/bookings?status=cancelled", liam).status()).isEqualTo(200);
    }

    @Test
    void cancelFollowsRn07AndPromotesFifo() {
        String ava = login("ava");
        assertThat(post(BOOKINGS + "/" + OLIVIA_IN_OPEN + "/cancel", login("liam"), null).code()).isEqualTo("not-found");
        Reply cancelled = post(BOOKINGS + "/" + VALENTINA_IN_WAITLIST_EVENT + "/cancel", ava, null);
        assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
        assertThat(cancelled.json().path("cancelledAt").asText()).isEqualTo("2027-03-01T12:00:00Z");
        assertThat(get(BOOKINGS + "/" + OLIVIA_WAITLISTED, ava).json().path("status").asText()).isEqualTo("waitlisted");
        post(BOOKINGS + "/" + AVA_IN_WAITLIST_EVENT + "/cancel", ava, null);
        assertThat(get(BOOKINGS + "/" + OLIVIA_WAITLISTED, ava).json().path("status").asText()).isEqualTo("confirmed");
        assertThat(get(BOOKINGS + "/" + SANTIAGO_WAITLISTED, ava).json().path("waitlistPosition").asInt()).isEqualTo(1);
        assertThat(post(BOOKINGS + "/" + AVA_IN_WAITLIST_EVENT + "/cancel", ava, null).code())
                .isEqualTo("invalid-transition");

        String closed = ownEvent(ava, "2027-03-01T13:00:00Z", "2027-03-01T14:00:00Z", 5, false, 120);
        String liam = login("liam");
        String b = book(liam, closed, 1, "0e000004-0000-4000-8000-000000000001").json().path("id").asText();
        assertThat(post(BOOKINGS + "/" + b + "/cancel", liam, null).code()).isEqualTo("cancellation-window-closed");
        assertThat(post(BOOKINGS + "/" + b + "/cancel", login("noah"), null).status()).isEqualTo(200);
    }

    @Test
    void promotionSkipsBookingsThatDoNotFitAndRaisingCapacityPromotes() {
        String ava = login("ava");
        String ev = ownEvent(ava, "2027-03-18T10:00:00Z", "2027-03-18T11:00:00Z", 6, true, 120);
        String noahBooking = book(login("noah"), ev, 1, "0e000005-0000-4000-8000-000000000001").json().path("id").asText();
        book(ava, ev, 5, "0e000005-0000-4000-8000-000000000002");
        String liamBooking = book(login("liam"), ev, 2, "0e000005-0000-4000-8000-000000000003").json().path("id").asText();
        String emmaBooking = book(login("emma"), ev, 1, "0e000005-0000-4000-8000-000000000004").json().path("id").asText();
        post(BOOKINGS + "/" + noahBooking + "/cancel", ava, null);
        assertThat(get(BOOKINGS + "/" + emmaBooking, ava).json().path("status").asText()).isEqualTo("confirmed");
        assertThat(get(BOOKINGS + "/" + liamBooking, ava).json().path("status").asText()).isEqualTo("waitlisted");
        String etag = get(EVENTS + "/" + ev, ava).header("ETag");
        Reply raised = patch(EVENTS + "/" + ev, ava, "{\"capacity\":8}", "If-Match", etag);
        assertThat(raised.json().path("seatsTaken").asInt()).isEqualTo(8);
        assertThat(get(BOOKINGS + "/" + liamBooking, ava).json().path("status").asText()).isEqualTo("confirmed");
    }

    @Test
    void checkInFollowsRn08() {
        String ava = login("ava");
        String ev = ownEvent(ava, "2027-03-01T12:10:00Z", "2027-03-01T13:10:00Z", 5, false, 0);
        String liam = login("liam");
        String b = book(liam, ev, 2, "0e000006-0000-4000-8000-000000000001").json().path("id").asText();
        assertThat(post(BOOKINGS + "/" + b + "/check-in", liam, null).code()).isEqualTo("forbidden");
        String noah = login("noah");
        Reply checked = post(BOOKINGS + "/" + b + "/check-in", noah, null);
        assertThat(checked.json().path("status").asText()).isEqualTo("checked_in");
        assertThat(checked.json().path("checkedInAt").asText()).endsWith("Z");
        assertThat(post(BOOKINGS + "/" + b + "/check-in", noah, null).code()).isEqualTo("invalid-transition");
        assertThat(post(BOOKINGS + "/" + b + "/cancel", noah, null).code()).isEqualTo("invalid-transition");
        assertThat(book(liam, ev, 1, "0e000006-0000-4000-8000-000000000002").code()).isEqualTo("booking-exists");
        String early = ownEvent(ava, "2027-03-01T13:00:00Z", "2027-03-01T14:00:00Z", 5, false, 0);
        String b2 = book(ava, early, 1, "0e000006-0000-4000-8000-000000000003").json().path("id").asText();
        assertThat(post(BOOKINGS + "/" + b2 + "/check-in", noah, null).code()).isEqualTo("check-in-window-closed");
    }

    @Test
    void cancellingAnEventCascadesButKeepsCheckedIn() {
        String ava = login("ava");
        String ev = ownEvent(ava, "2027-03-01T12:10:00Z", "2027-03-01T13:10:00Z", 4, true, 0);
        String liamBooking = book(login("liam"), ev, 3, "0e000007-0000-4000-8000-000000000001").json().path("id").asText();
        String emmaBooking = book(login("emma"), ev, 1, "0e000007-0000-4000-8000-000000000002").json().path("id").asText();
        String avaBooking = book(ava, ev, 2, "0e000007-0000-4000-8000-000000000003").json().path("id").asText();
        post(BOOKINGS + "/" + liamBooking + "/check-in", ava, null);
        Reply cancelled = post(EVENTS + "/" + ev + "/cancel", ava, null);
        assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
        assertThat(cancelled.json().path("seatsTaken").asInt()).isEqualTo(3);
        assertThat(get(BOOKINGS + "/" + liamBooking, ava).json().path("status").asText()).isEqualTo("checked_in");
        assertThat(get(BOOKINGS + "/" + emmaBooking, ava).json().path("status").asText()).isEqualTo("cancelled");
        assertThat(get(BOOKINGS + "/" + avaBooking, ava).json().path("waitlistPosition").isNull()).isTrue();
        assertThat(book(login("sofia"), ev, 1, "0e000007-0000-4000-8000-000000000004").code())
                .isEqualTo("event-not-bookable");
    }

    @Test
    void attendeeCsvIsDefusedAndLimitedToAttendees() {
        Reply csv = get(EVENTS + "/" + EVENT_OPEN + "/bookings.csv", login("noah"));
        assertThat(csv.header("Content-Type")).isEqualTo("text/csv; charset=utf-8");
        assertThat(csv.header("Content-Disposition")).isEqualTo("attachment; filename=\"attendees-" + EVENT_OPEN + ".csv\"");
        assertThat(csv.body()).startsWith("bookingId,displayName,email,seats,status,createdAt,checkedInAt\r\n");
        assertThat(csv.body()).contains("\"'=HYPERLINK(\"\"http://evil.example\"\")\"");
        assertThat(csv.body()).doesNotContain(",cancelled,").doesNotContain("ava@aforo.example");
        assertThat(csv.body().split("\r\n")).hasSize(6);
        assertThat(get(EVENTS + "/" + EVENT_OPEN + "/bookings.csv", login("liam")).code()).isEqualTo("forbidden");
    }
}
