package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import dev.aforo.infrastructure.webhook.WebhookDispatcher;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Webhook subscriptions API, outbox deliveries and the dispatcher against a local receiver. */
class WebhookApiTest extends ApiTestSupport {

    private static final String HOOKS = org(NORTHWIND) + "/webhooks";
    private static final String SEED_HOOK = "02cf46f5-8079-5904-aa93-ed83a3ead708";
    private static final int PORT = 20190;

    @Autowired
    private WebhookDispatcher dispatcher;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private HttpServer receiver;
    private final List<Map<String, String>> received = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startReceiver() throws IOException {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
        receiver.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(Map.of("path", exchange.getRequestURI().getPath(), "body", body,
                    "type", String.valueOf(exchange.getRequestHeaders().getFirst("Aforo-Event-Type")),
                    "signature", String.valueOf(exchange.getRequestHeaders().getFirst("Aforo-Signature")),
                    "id", String.valueOf(exchange.getRequestHeaders().getFirst("Aforo-Delivery-Id")),
                    "traceparent", String.valueOf(exchange.getRequestHeaders().getFirst("traceparent"))));
            int status = exchange.getRequestURI().getPath().startsWith("/fail") ? 500 : 204;
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        receiver.start();
    }

    @AfterEach
    void stopReceiver() {
        receiver.stop(0);
    }

    private JsonNode subscribe(String ava, String path, String events) {
        Reply created = post(HOOKS, ava, "{\"url\":\"http://127.0.0.1:" + PORT + path + "\",\"events\":" + events + "}");
        assertThat(created.status()).isEqualTo(201);
        return created.json();
    }

    @Test
    void subscriptionsAreOwnerOnlyAndTheSecretIsShownOnce() {
        String ava = login("ava");
        JsonNode hook = subscribe(ava, "/ok", "[\"booking.confirmed\"]");
        assertThat(hook.path("secret").asText()).matches("^whsec_[0-9a-f]{64}$");
        String id = hook.path("id").asText();
        Reply read = get(HOOKS + "/" + id, ava);
        assertThat(read.json().has("secret")).isFalse();
        assertThat(get(HOOKS, ava).json().path("data")).hasSize(2);
        assertThat(get(HOOKS, login("noah")).code()).isEqualTo("forbidden");
        assertThat(post(HOOKS, ava, "{\"url\":\"ftp://x/hooks\",\"events\":[\"booking.confirmed\"]}").code())
                .isEqualTo("validation-failed");
        assertThat(post(HOOKS, ava, "{\"url\":\"http://127.0.0.1/x\",\"events\":[]}").code())
                .isEqualTo("validation-failed");
        assertThat(delete(HOOKS + "/" + id, ava).code()).isEqualTo("precondition-required");
        assertThat(delete(HOOKS + "/" + id, ava, "If-Match", "\"0\"").code()).isEqualTo("precondition-failed");
        assertThat(delete(HOOKS + "/" + id, ava, "If-Match", read.header("ETag")).status()).isEqualTo(204);
        assertThat(get(HOOKS + "/" + id, ava).code()).isEqualTo("not-found");
        assertThat(post(HOOKS + "/" + SEED_HOOK + "/deliveries/00000000-0000-4000-8000-000000000000/redeliver",
                login("emma"), null).code()).isEqualTo("not-found");
    }

    @Test
    void deliveriesAreWrittenWithTheChangeAndSentSigned() throws Exception {
        String ava = login("ava");
        JsonNode hook = subscribe(ava, "/ok", "[\"booking.confirmed\",\"booking.cancelled\"]");
        Reply booked = post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("emma"), "{\"seats\":1}",
                "Idempotency-Key", "0e000201-0000-4000-8000-000000000001");
        String bookingId = booked.json().path("id").asText();
        post(org(NORTHWIND) + "/bookings/" + bookingId + "/cancel", ava, null);
        JsonNode listed = get(HOOKS + "/" + hook.path("id").asText() + "/deliveries", ava).json().path("data");
        assertThat(listed).hasSize(2);
        assertThat(listed.get(0).path("eventType").asText()).isEqualTo("booking.cancelled");
        assertThat(get(HOOKS + "/" + SEED_HOOK + "/deliveries", ava).json().path("data")).hasSize(2);

        awaitReceived(2);
        dispatcher.dispatchDue();
        Map<String, String> first = received.stream().filter(r -> r.get("path").equals("/ok")).findFirst().orElseThrow();
        assertThat(first.get("type")).isEqualTo("booking.confirmed");
        String[] parts = first.get("signature").split(",");
        long t = Long.parseLong(parts[0].substring(2));
        assertThat(parts[1]).isEqualTo("v1=" + hmac(hook.path("secret").asText(), t + "." + first.get("body")));
        assertThat(first.get("body")).contains("\"type\":\"booking.confirmed\"").contains(bookingId);
        awaitStatus(hook.path("id").asText(), ava, "succeeded", 2);
    }

    @Test
    void failuresAreRetriedLaterAndRedeliverRetriesTheSameDelivery() throws Exception {
        String ava = login("ava");
        JsonNode hook = subscribe(ava, "/fail", "[\"booking.confirmed\"]");
        String hookId = hook.path("id").asText();
        post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("sofia"), "{\"seats\":1}",
                "Idempotency-Key", "0e000202-0000-4000-8000-000000000001");
        JsonNode delivery = awaitAttempted(hookId, ava);
        assertThat(delivery.path("status").asText()).isEqualTo("pending");
        assertThat(delivery.path("responseStatus").asInt()).isEqualTo(500);
        assertThat(delivery.path("nextAttemptAt").isNull()).isFalse();
        // Spec 1.1 (#17): wire times follow the business clock (frozen), not the real one.
        java.time.Instant created = java.time.Instant.parse(delivery.path("createdAt").asText());
        assertThat(created).isEqualTo(java.time.Instant.parse("2027-03-01T12:00:00Z"));
        assertThat(java.time.Instant.parse(delivery.path("lastAttemptAt").asText())).isEqualTo(created);
        assertThat(java.time.Instant.parse(delivery.path("nextAttemptAt").asText()))
                .isEqualTo(created.plusSeconds(60));
        Reply redo = post(HOOKS + "/" + hookId + "/deliveries/" + delivery.path("id").asText() + "/redeliver", ava, null);
        assertThat(redo.status()).isEqualTo(202);
        assertThat(redo.json().path("id")).isEqualTo(delivery.path("id"));
        long deadline = System.currentTimeMillis() + 5000;
        while (attempts(hookId, ava) < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(attempts(hookId, ava)).isEqualTo(2);
        assertThat(get(HOOKS + "/" + hookId + "/deliveries", ava).json().path("data")).hasSize(1);
    }

    @Test
    void attemptsContinueTheTraceOfTheChange() throws Exception {
        String ava = login("ava");
        subscribe(ava, "/ok", "[\"booking.confirmed\"]");
        post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("emma"), "{\"seats\":1}",
                "Idempotency-Key", "0e000203-0000-4000-8000-000000000001",
                "traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        long deadline = System.currentTimeMillis() + 5000;
        while (received.stream().noneMatch(r -> r.get("path").equals("/ok")) && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        Map<String, String> hit = received.stream().filter(r -> r.get("path").equals("/ok")).findFirst().orElseThrow();
        assertThat(hit.get("traceparent")).matches("^00-4bf92f3577b34da6a3ce929d0e0e4736-[0-9a-f]{16}-01$");
    }

    @Test
    void aBrokenDeliveryCountsAsFailedAndDoesNotBlockOthers() throws Exception {
        String ava = login("ava");
        JsonNode broken = subscribe(ava, "/ok-broken", "[\"booking.confirmed\"]");
        JsonNode healthy = subscribe(ava, "/ok", "[\"booking.confirmed\"]");
        jdbc.update("update aforo.webhook_subscriptions set secret_ciphertext = 'not-a-ciphertext' where id = ?",
                java.util.UUID.fromString(broken.path("id").asText()));
        JsonNode invalidUrl = subscribe(ava, "/ok-url", "[\"booking.confirmed\"]");
        jdbc.update("update aforo.webhook_subscriptions set url = 'http://127.0.0.1:20190/a b' where id = ?",
                java.util.UUID.fromString(invalidUrl.path("id").asText()));
        post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("emma"), "{\"seats\":1}",
                "Idempotency-Key", "0e000204-0000-4000-8000-000000000001");
        awaitStatus(healthy.path("id").asText(), ava, "succeeded", 1);
        for (JsonNode hook : new JsonNode[] {broken, invalidUrl}) {
            JsonNode d = awaitAttempted(hook.path("id").asText(), ava);
            assertThat(d.path("attempts").asInt()).isEqualTo(1);
            assertThat(d.path("status").asText()).isEqualTo("pending");
            assertThat(d.path("responseStatus").isNull()).isTrue();
        }
        assertThat(received.stream().filter(r -> r.get("path").startsWith("/ok-"))).isEmpty();
    }

    private int attempts(String hookId, String token) {
        return get(HOOKS + "/" + hookId + "/deliveries", token).json().path("data").get(0).path("attempts").asInt();
    }

    private JsonNode awaitAttempted(String hookId, String token) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode d = get(HOOKS + "/" + hookId + "/deliveries", token).json().path("data").get(0);
            if (d.path("attempts").asInt() >= 1) {
                return d;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("no attempt within 5 s");
    }

    private void awaitReceived(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (received.stream().filter(r -> r.get("path").equals("/ok")).count() < count
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertThat(received.stream().filter(r -> r.get("path").equals("/ok")).map(r -> r.get("type")))
                .containsExactly("booking.confirmed", "booking.cancelled");
    }

    private void awaitStatus(String hookId, String token, String status, int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        JsonNode data = null;
        while (System.currentTimeMillis() < deadline) {
            data = get(HOOKS + "/" + hookId + "/deliveries", token).json().path("data");
            long done = 0;
            for (JsonNode d : data) {
                done += d.path("status").asText().equals(status) ? 1 : 0;
            }
            if (done == count) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("deliveries not " + status + ": " + data);
    }

    private static String hmac(String secret, String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return java.util.HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }
}
