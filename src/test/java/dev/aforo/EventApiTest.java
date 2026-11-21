package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** Events: RN-01 visibility and publish, RN-09 patch, cancel transitions, listing, availability. */
class EventApiTest extends ApiTestSupport {

    private static final String EVENTS = org(NORTHWIND) + "/events";

    @Test
    void draftsAreInvisibleToMembersAndVisibleToStaff() {
        String liam = login("liam");
        assertThat(get(EVENTS + "/" + EVENT_DRAFT, liam).code()).isEqualTo("not-found");
        assertThat(get(EVENTS + "/" + EVENT_DRAFT + "/availability", liam).code()).isEqualTo("not-found");
        assertThat(get(EVENTS + "?status=draft&limit=100", liam).json().path("data")).isEmpty();
        String noah = login("noah");
        assertThat(get(EVENTS + "/" + EVENT_DRAFT, noah).json().path("status").asText()).isEqualTo("draft");
        assertThat(get(EVENTS + "?status=draft&limit=100", noah).json().path("data")).isNotEmpty();
    }

    @Test
    void finishedIsDerivedAndCountersAreComputed() {
        String emma = login("emma");
        JsonNode finished = get(EVENTS + "/" + EVENT_FINISHED, emma).json();
        assertThat(finished.path("status").asText()).isEqualTo("finished");
        assertThat(finished.path("seatsTaken").asInt()).isEqualTo(9);
        JsonNode open = get(EVENTS + "/" + EVENT_OPEN, emma).json();
        assertThat(open.path("seatsTaken").asInt()).isEqualTo(12);
        assertThat(open.path("start").asText()).isEqualTo("2027-03-12T14:00:00Z");
        JsonNode list = get(EVENTS + "?status=finished&limit=100", emma).json().path("data");
        assertThat(list).isNotEmpty().allSatisfy(e -> assertThat(e.path("status").asText()).isEqualTo("finished"));
    }

    @Test
    void ownerCreatesADraftAndPublishesItOnce() {
        String ava = login("ava");
        Reply created = post(EVENTS, ava, "{\"venueId\":\"" + VENUE_LAB + "\",\"title\":\"Publish flow\","
                + "\"start\":\"2027-03-20T10:00:00Z\",\"end\":\"2027-03-20T12:00:00Z\",\"capacity\":10}");
        assertThat(created.status()).isEqualTo(201);
        JsonNode event = created.json();
        assertThat(event.path("status").asText()).isEqualTo("draft");
        assertThat(event.path("version").asInt()).isEqualTo(1);
        assertThat(event.path("waitlistEnabled").asBoolean()).isFalse();
        assertThat(event.path("cancellationWindowMinutes").asInt()).isEqualTo(120);
        String id = event.path("id").asText();
        assertThat(created.header("Location")).isEqualTo(EVENTS + "/" + id);
        Reply published = post(EVENTS + "/" + id + "/publish", ava, null);
        assertThat(published.json().path("status").asText()).isEqualTo("published");
        assertThat(published.json().path("version").asInt()).isEqualTo(2);
        assertThat(published.header("ETag")).isNotEqualTo(created.header("ETag"));
        assertThat(post(EVENTS + "/" + id + "/publish", ava, null).code()).isEqualTo("invalid-transition");
        assertThat(post(EVENTS + "/" + EVENT_CANCELLED + "/publish", ava, null).code()).isEqualTo("invalid-transition");
    }

    @Test
    void createValidatesTimesAndVenue() {
        String ava = login("ava");
        assertThat(post(EVENTS, ava, "{\"venueId\":\"" + VENUE_LAB + "\",\"title\":\"Past\","
                + "\"start\":\"2027-02-28T10:00:00Z\",\"end\":\"2027-02-28T12:00:00Z\",\"capacity\":10}").code())
                .isEqualTo("validation-failed");
        assertThat(post(EVENTS, ava, "{\"venueId\":\"" + VENUE_LAB + "\",\"title\":\"Backwards\","
                + "\"start\":\"2027-03-20T12:00:00Z\",\"end\":\"2027-03-20T10:00:00Z\",\"capacity\":10}").code())
                .isEqualTo("validation-failed");
        assertThat(post(EVENTS, ava, "{\"venueId\":\"91ceb71d-0825-536c-a2f9-cbcac66e1849\",\"title\":\"Foreign venue\","
                + "\"start\":\"2027-03-20T10:00:00Z\",\"end\":\"2027-03-20T12:00:00Z\",\"capacity\":10}").code())
                .isEqualTo("validation-failed");
        assertThat(post(EVENTS, login("noah"), "{\"venueId\":\"" + VENUE_LAB + "\",\"title\":\"Staff\","
                + "\"start\":\"2027-03-20T10:00:00Z\",\"end\":\"2027-03-20T12:00:00Z\",\"capacity\":10}").code())
                .isEqualTo("forbidden");
    }

    @Test
    void patchFollowsRn09() {
        String ava = login("ava");
        String path = EVENTS + "/" + EVENT_OPEN;
        String etag = get(path, ava).header("ETag");
        assertThat(patch(path, ava, "{\"start\":\"2027-03-12T17:00:00Z\"}", "If-Match", etag).code())
                .isEqualTo("validation-failed");
        assertThat(patch(path, ava, "{\"status\":\"cancelled\"}", "If-Match", etag).code()).isEqualTo("validation-failed");
        assertThat(patch(path, ava, "{\"capacity\":11}", "If-Match", etag).code()).isEqualTo("capacity-below-taken");
        assertThat(get(path, ava).header("ETag")).isEqualTo(etag);
        Reply updated = patch(path, ava, "{\"capacity\":12,\"description\":\"Now with a description\"}", "If-Match", etag);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.json().path("capacity").asInt()).isEqualTo(12);
        assertThat(updated.json().path("version").asInt()).isEqualTo(2);
        assertThat(patch(path, ava, "{\"title\":\"Lost update\"}", "If-Match", etag).code())
                .isEqualTo("precondition-failed");
        assertThat(get(path + "/availability", ava).json().path("seatsAvailable").asInt()).isZero();
    }

    @Test
    void cancelledAndFinishedEventsAreNotEditableNorCancellable() {
        String ava = login("ava");
        for (String id : new String[] {EVENT_CANCELLED, EVENT_FINISHED}) {
            String etag = get(EVENTS + "/" + id, ava).header("ETag");
            assertThat(patch(EVENTS + "/" + id, ava, "{\"title\":\"x\"}", "If-Match", etag).code())
                    .isEqualTo("event-not-editable");
            assertThat(post(EVENTS + "/" + id + "/cancel", ava, null).code()).isEqualTo("invalid-transition");
        }
        Reply cancelled = post(EVENTS + "/" + EVENT_DRAFT + "/cancel", ava, null);
        assertThat(cancelled.json().path("status").asText()).isEqualTo("cancelled");
        assertThat(cancelled.json().path("version").asInt()).isEqualTo(2);
        assertThat(post(EVENTS + "/" + EVENT_OPEN + "/cancel", login("noah"), null).code()).isEqualTo("forbidden");
    }

    @Test
    void listFiltersAndOrdersByStart() {
        String liam = login("liam");
        JsonNode day = get(EVENTS + "?from=2027-03-03T14:00:00Z&to=2027-03-03T14:00:01Z", liam).json().path("data");
        assertThat(day).anySatisfy(e -> assertThat(e.path("id").asText()).isEqualTo(EVENT_FULL));
        JsonNode before = get(EVENTS + "?from=2027-03-03T00:00:00Z&to=2027-03-03T14:00:00Z", liam).json().path("data");
        assertThat(before).noneSatisfy(e -> assertThat(e.path("id").asText()).isEqualTo(EVENT_FULL));
        JsonNode byTitle = get(EVENTS + "?q=INTRO TO API&limit=100", liam).json().path("data");
        assertThat(byTitle).anySatisfy(e -> assertThat(e.path("id").asText()).isEqualTo(EVENT_FULL));
        JsonNode atHall = get(EVENTS + "?venueId=" + VENUE_HALL + "&limit=100", liam).json().path("data");
        assertThat(atHall).allSatisfy(e -> assertThat(e.path("venueId").asText()).isEqualTo(VENUE_HALL));
        JsonNode all = get(EVENTS + "?limit=100", liam).json().path("data");
        for (int i = 1; i < all.size(); i++) {
            assertThat(all.get(i).path("start").asText()).isGreaterThanOrEqualTo(all.get(i - 1).path("start").asText());
        }
        assertThat(get(EVENTS + "?status=sold-out", liam).code()).isEqualTo("malformed-request");
        assertThat(get(EVENTS + "?from=yesterday", liam).code()).isEqualTo("malformed-request");
        assertThat(get(EVENTS + "?venueId=nope", liam).code()).isEqualTo("malformed-request");
    }

    @Test
    void listPagesWithCursorsAcrossEqualStarts() {
        String noah = login("noah");
        JsonNode all = get(EVENTS + "?limit=100", noah).json().path("data");
        StringBuilder seen = new StringBuilder();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = get(EVENTS + "?limit=3" + (cursor == null ? "" : "&cursor=" + cursor), noah).json();
            page.path("data").forEach(e -> seen.append(e.path("id").asText()).append(','));
            cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
            pages++;
        } while (cursor != null && pages < 50);
        StringBuilder expected = new StringBuilder();
        all.forEach(e -> expected.append(e.path("id").asText()).append(','));
        assertThat(seen.toString()).isEqualTo(expected.toString());
    }

    @Test
    void availabilityHasItsOwnEtagAnd304() {
        String sofia = login("sofia");
        String path = EVENTS + "/" + EVENT_OPEN_WAITLIST + "/availability";
        Reply first = get(path, sofia);
        assertThat(first.header("Cache-Control")).contains("no-cache");
        assertThat(first.json().path("seatsTaken").asInt()).isEqualTo(9);
        assertThat(first.json().path("waitlistCapacity").asInt()).isEqualTo(10);
        Reply notModified = get(path, sofia, "If-None-Match", first.header("ETag"));
        assertThat(notModified.status()).isEqualTo(304);
        assertThat(notModified.body()).isEmpty();
        assertThat(notModified.header("ETag")).isEqualTo(first.header("ETag"));
        assertThat(get(path, sofia, "If-None-Match", "\"something-else\"").status()).isEqualTo(200);
    }

    @Test
    void foreignEventsAreNotFoundThroughAnyPath() {
        String ava = login("ava");
        assertThat(get(org(ATENEO) + "/events/" + EVENT_ATENEO, ava).code()).isEqualTo("not-found");
        assertThat(get(EVENTS + "/" + EVENT_ATENEO, ava).code()).isEqualTo("not-found");
        assertThat(patch(EVENTS + "/" + EVENT_ATENEO, ava, "{\"title\":\"Hijacked\"}", "If-Match", "\"0\"").code())
                .isEqualTo("not-found");
    }
}
