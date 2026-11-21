package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * Security review F-01 / code review m7: one deadline per attempt covers headers and body, so a
 * receiver that answers 200 and trickles its body forever cannot stall the dispatcher. The
 * deadline is shortened to 1.5 s here (10 s by default).
 */
@TestPropertySource(properties = "aforo.webhooks.timeout-ms=1500")
class WebhookDeadlineTest extends ApiTestSupport {

    private static final int PORT = 20191;

    private HttpServer receiver;

    @BeforeEach
    void startTricklingReceiver() throws IOException {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
        receiver.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        receiver.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream body = exchange.getResponseBody()) {
                for (int i = 0; i < 100; i++) {
                    body.write('.');
                    body.flush();
                    Thread.sleep(200);
                }
            } catch (InterruptedException | IOException e) {
                Thread.currentThread().interrupt();
            }
        });
        receiver.start();
    }

    @AfterEach
    void stopReceiver() {
        receiver.stop(0);
    }

    @Test
    void aTricklingReceiverTimesOutAndIsRecordedAsAFailure() throws Exception {
        String ava = login("ava");
        String hook = post(org(NORTHWIND) + "/webhooks", ava, "{\"url\":\"http://127.0.0.1:" + PORT
                + "/slow\",\"events\":[\"booking.confirmed\"]}").json().path("id").asText();
        post(org(NORTHWIND) + "/events/" + EVENT_OPEN + "/bookings", login("emma"), "{\"seats\":1}",
                "Idempotency-Key", "0e000401-0000-4000-8000-000000000001");
        long started = System.currentTimeMillis();
        JsonNode delivery = null;
        while (System.currentTimeMillis() - started < 8000) {
            delivery = get(org(NORTHWIND) + "/webhooks/" + hook + "/deliveries", ava).json().path("data").get(0);
            if (delivery.path("attempts").asInt() >= 1) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(delivery.path("attempts").asInt()).isEqualTo(1);
        assertThat(delivery.path("status").asText()).isEqualTo("pending");
        assertThat(delivery.path("responseStatus").isNull()).isTrue();
        assertThat(System.currentTimeMillis() - started).isLessThan(8000);
    }
}
