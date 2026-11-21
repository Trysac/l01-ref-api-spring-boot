package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.ApiException;
import dev.aforo.application.BookingService;
import dev.aforo.application.Caller;
import dev.aforo.application.Payload;
import dev.aforo.application.port.SchemaValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Sheet S9: own race test with an {@code ExecutorService} of virtual threads. 500 distinct users
 * book one seat each, at the same time, on a 50-seat event with the waitlist enabled: exactly 50
 * are confirmed, 25 waitlisted and 425 get {@code event-full} (RN-04). Concurrent requests with
 * the same Idempotency-Key create exactly one booking (RN-05).
 */
class BookingRaceTest extends ApiTestSupport {

    private static final int USERS = 500;
    private static final int CAPACITY = 50;

    @Autowired
    private BookingService bookings;

    @Autowired
    private SchemaValidator schemas;

    private String publishedEvent(String ava, int capacity, boolean waitlist) {
        Reply created = post(org(NORTHWIND) + "/events", ava, "{\"venueId\":\"" + VENUE_HALL + "\",\"title\":\"Race\","
                + "\"start\":\"2027-03-20T10:00:00Z\",\"end\":\"2027-03-20T12:00:00Z\",\"capacity\":" + capacity
                + ",\"waitlistEnabled\":" + waitlist + "}");
        String id = created.json().path("id").asText();
        post(org(NORTHWIND) + "/events/" + id + "/publish", ava, null);
        return id;
    }

    private List<UUID> users(String prefix, int count) {
        Reply reply = post("/__test__/users", null,
                "{\"orgId\":\"" + NORTHWIND + "\",\"count\":" + count + ",\"emailPrefix\":\"" + prefix + "\"}");
        List<UUID> ids = new ArrayList<>();
        reply.json().path("users").forEach(u -> ids.add(UUID.fromString(u.path("id").asText())));
        return ids;
    }

    private String attempt(UUID user, String event, String key) {
        try {
            BookingService.Outcome outcome = bookings.create(new Caller(user, "0".repeat(32)), NORTHWIND, event, key,
                    Payload.of("{\"seats\":1}".getBytes(), schemas));
            return switch (outcome) {
                case BookingService.Created created -> created.booking().status();
                case BookingService.Rejected rejected -> {
                    bookings.recordRejection(rejected, new byte[] {'{', '}'}, "en");
                    yield rejected.problem().code();
                }
                case BookingService.Replayed replayed -> "replay-" + replayed.status();
            };
        } catch (ApiException e) {
            return e.problem().code();
        }
    }

    private List<String> race(int threads, Function<Integer, Callable<String>> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                Callable<String> call = task.apply(i);
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<String> results = new ArrayList<>();
            for (Future<String> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    @Test
    void fiveHundredVirtualThreadsNeverOversell() throws Exception {
        String ava = login("ava");
        String event = publishedEvent(ava, CAPACITY, true);
        List<UUID> racers = users("race", USERS);
        List<String> outcomes = race(USERS, i -> () -> attempt(racers.get(i), event, UUID.randomUUID().toString()));
        Map<String, Long> counts = outcomes.stream().collect(Collectors.groupingBy(Function.identity(),
                Collectors.counting()));
        assertThat(counts).containsEntry("confirmed", 50L).containsEntry("waitlisted", 25L)
                .containsEntry("event-full", 425L).hasSize(3);
        JsonNode availability = get(org(NORTHWIND) + "/events/" + event + "/availability", ava).json();
        assertThat(availability.path("seatsTaken").asInt()).isEqualTo(CAPACITY);
        assertThat(availability.path("waitlistTaken").asInt()).isEqualTo(25);
        JsonNode waitlist = get(org(NORTHWIND) + "/events/" + event + "/bookings?status=waitlisted&limit=100", ava)
                .json().path("data");
        assertThat(waitlist).hasSize(25);
        for (int i = 0; i < waitlist.size(); i++) {
            assertThat(waitlist.get(i).path("waitlistPosition").asInt()).isEqualTo(i + 1);
        }
    }

    @Test
    void concurrentRequestsWithOneKeyCreateOneBooking() throws Exception {
        String ava = login("ava");
        String event = publishedEvent(ava, 10, false);
        UUID user = users("solo", 1).get(0);
        String key = UUID.randomUUID().toString();
        List<String> outcomes = race(20, i -> () -> attempt(user, event, key));
        assertThat(outcomes.stream().filter("confirmed"::equals)).hasSize(1);
        assertThat(outcomes).allMatch(o -> o.equals("confirmed") || o.equals("replay-201")
                || o.equals("idempotency-in-progress"));
        assertThat(get(org(NORTHWIND) + "/events/" + event + "/availability", ava).json().path("seatsTaken").asInt())
                .isEqualTo(1);

        UUID twin = users("twin", 1).get(0);
        List<String> twins = race(20, i -> () -> attempt(twin, event, UUID.randomUUID().toString()));
        assertThat(twins.stream().filter("confirmed"::equals)).hasSize(1);
        assertThat(twins.stream().filter("booking-exists"::equals)).hasSize(19);
    }
}
