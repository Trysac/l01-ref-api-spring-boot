package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/** Problem shape (RFC 9457 + catalog) and localization (RN-14). */
class ProblemApiTest extends ApiTestSupport {

    @Test
    void problemHasCatalogTypeInstanceAndTraceId() {
        String liam = login("liam");
        Reply reply = get(org(NORTHWIND) + "/events/" + EVENT_DRAFT, liam);
        assertThat(reply.status()).isEqualTo(404);
        assertThat(reply.header("Content-Type")).contains("application/problem+json");
        JsonNode body = reply.json();
        assertThat(body.path("type").asText()).isEqualTo(TYPE_BASE + "not-found");
        assertThat(body.path("status").asInt()).isEqualTo(404);
        assertThat(body.path("instance").asText()).isEqualTo(org(NORTHWIND) + "/events/" + EVENT_DRAFT);
        assertThat(body.path("traceId").asText()).matches("^[0-9a-f]{32}$");
    }

    @Test
    void titlesFollowAcceptLanguageButTypeAndCodeDoNot() {
        Reply es = get("/api/v1/me", null, "Accept-Language", "es");
        assertThat(es.header("Content-Language")).isEqualTo("es");
        assertThat(es.json().path("title").asText()).isEqualTo("Se requiere autenticación");
        Reply first = get("/api/v1/me", null, "Accept-Language", "fr-FR, es-PE;q=0.9, en;q=0.8");
        assertThat(first.header("Content-Language")).isEqualTo("es");
        Reply fallback = get("/api/v1/me", null, "Accept-Language", "de-DE");
        assertThat(fallback.header("Content-Language")).isEqualTo("en");
        assertThat(fallback.json().path("title").asText()).isEqualTo("Authentication required");
        assertThat(fallback.json().path("type")).isEqualTo(es.json().path("type"));
        assertThat(get("/api/v1/me", null).header("Content-Language")).isEqualTo("en");
    }

    @Test
    void fieldMessagesAreLocalizedAndFieldsAreNot() {
        String ava = login("ava");
        Reply es = post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"\",\"timezone\":\"UTC\"}", "Accept-Language", "es");
        assertThat(es.json().path("title").asText()).isEqualTo("La validación falló");
        JsonNode error = es.json().path("errors").get(0);
        assertThat(error.path("field").asText()).isEqualTo("/name");
        assertThat(error.path("message").asText()).startsWith("Debe tener");
        Reply en = post(org(NORTHWIND) + "/venues", ava, "{\"name\":\"\",\"timezone\":\"UTC\"}");
        assertThat(en.json().path("errors").get(0).path("message").asText()).startsWith("Must have");
    }
}
