package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** Operational endpoints and correlation headers (spec §3.7). */
class OperationalApiTest extends ApiTestSupport {

    @Test
    void healthAndReadinessAreOk() {
        assertThat(get("/healthz", null).json().path("status").asText()).isEqualTo("ok");
        Reply ready = get("/readyz", null);
        assertThat(ready.status()).isEqualTo(200);
        assertThat(ready.json().path("checks").path("database").asText()).isEqualTo("ok");
    }

    @Test
    void metricsArePrometheusText() {
        Reply reply = get("/metrics", null);
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.header("Content-Type")).contains("text/plain");
        assertThat(reply.body()).contains("jvm_");
    }

    @Test
    void jwksPublishesOnlyThePublicP256Key() {
        JsonNode key = get("/.well-known/jwks.json", null).json().path("keys").get(0);
        assertThat(key.path("kty").asText()).isEqualTo("EC");
        assertThat(key.path("alg").asText()).isEqualTo("ES256");
        assertThat(key.path("crv").asText()).isEqualTo("P-256");
        assertThat(key.path("kid").asText()).isNotBlank();
        assertThat(key.has("d")).isFalse();
    }

    @Test
    void servesTheContractAsJson() {
        Reply reply = get("/openapi.json", null);
        assertThat(reply.header("Content-Type")).contains("application/json");
        assertThat(reply.json().path("openapi").asText()).startsWith("3.1");
        assertThat(reply.json().path("info").path("version").asText()).isEqualTo("1.0.0");
    }

    @Test
    void echoesOrGeneratesRequestIdAndSetsNosniff() {
        Reply echoed = get("/healthz", null, "X-Request-Id", "req-123");
        assertThat(echoed.header("X-Request-Id")).isEqualTo("req-123");
        assertThat(echoed.header("X-Content-Type-Options")).isEqualTo("nosniff");
        Reply generated = get("/api/v1/me", null);
        assertThat(generated.header("X-Request-Id")).isNotBlank();
        assertThat(generated.header("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void problemTraceIdComesFromTraceparent() {
        Reply reply = get("/api/v1/me", null, "traceparent", "00-abcdefabcdefabcdefabcdefabcdef12-1234567890abcdef-01");
        assertThat(reply.json().path("traceId").asText()).isEqualTo("abcdefabcdefabcdefabcdefabcdef12");
        Reply generated = get("/api/v1/me", null, "traceparent", "garbage");
        assertThat(generated.json().path("traceId").asText()).matches("^[0-9a-f]{32}$");
    }
}
