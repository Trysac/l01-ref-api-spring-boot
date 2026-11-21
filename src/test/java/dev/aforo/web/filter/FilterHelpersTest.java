package dev.aforo.web.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class FilterHelpersTest {

    @Test
    void firstSupportedLanguageWinsAndDefaultsToEnglish() {
        assertThat(CorrelationFilter.language(null)).isEqualTo("en");
        assertThat(CorrelationFilter.language("es")).isEqualTo("es");
        assertThat(CorrelationFilter.language("fr-FR, es-PE;q=0.9, en;q=0.8")).isEqualTo("es");
        assertThat(CorrelationFilter.language("es;q=0, en")).isEqualTo("en");
        assertThat(CorrelationFilter.language("de-DE")).isEqualTo("en");
    }

    @Test
    void languagesAreRankedByQualityAsInRfc9110() {
        assertThat(CorrelationFilter.language("en;q=0.5, es;q=0.9")).isEqualTo("es");
        assertThat(CorrelationFilter.language("en;q=0.8, es;q=0.8")).isEqualTo("en");
        assertThat(CorrelationFilter.language("es;q=0, en;q=0.1")).isEqualTo("en");
        assertThat(CorrelationFilter.language("en-US;q=0.2, es-PE;q=0.3")).isEqualTo("es");
        assertThat(CorrelationFilter.language("es;q=0.4, en")).isEqualTo("en");
        assertThat(CorrelationFilter.language("es;q=0, en;q=0")).isEqualTo("en");
        assertThat(CorrelationFilter.language("es;q=abc, en;q=0.1")).isEqualTo("en");
        assertThat(CorrelationFilter.language("fr;q=1, es;q=0.001")).isEqualTo("es");
    }

    @Test
    void traceIdComesFromAValidTraceparent() {
        assertThat(CorrelationFilter.traceId("00-abcdefabcdefabcdefabcdefabcdef12-1234567890abcdef-01", null))
                .isEqualTo("abcdefabcdefabcdefabcdefabcdef12");
        assertThat(CorrelationFilter.traceId("00-00000000000000000000000000000000-1234567890abcdef-01", null))
                .matches("^[0-9a-f]{32}$").isNotEqualTo("0".repeat(32));
        assertThat(CorrelationFilter.traceId(null, null)).matches("^[0-9a-f]{32}$");
        assertThat(CorrelationFilter.traceId(null, "0123456789abcdef0123456789abcdef"))
                .isEqualTo("0123456789abcdef0123456789abcdef");
        assertThat(CorrelationFilter.traceId("00-abcdefabcdefabcdefabcdefabcdef12-1234567890abcdef-01",
                "0123456789abcdef0123456789abcdef")).isEqualTo("abcdefabcdefabcdefabcdefabcdef12");
    }

    @Test
    void aFailureInsideALaterFilterIsAnsweredWithACatalogProblem() throws Exception {
        CorrelationFilter filter = new CorrelationFilter(new dev.aforo.web.support.ProblemWriter(), () -> null);
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/me");
        request.addHeader("X-Request-Id", "req-a8");
        org.springframework.mock.web.MockHttpServletResponse response =
                new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new IllegalStateException("database down");
        });
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"code\":\"internal-error\"");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("req-a8");
    }

    @Test
    void forwardedForIsTrustedOnlyFromConfiguredProxies() {
        assertThat(ClientAddress.resolve("10.0.0.1", "203.0.113.9", Set.of())).isEqualTo("10.0.0.1");
        assertThat(ClientAddress.resolve("10.0.0.1", "203.0.113.9, 10.0.0.2", Set.of("10.0.0.1", "10.0.0.2")))
                .isEqualTo("203.0.113.9");
        assertThat(ClientAddress.resolve("10.0.0.1", null, Set.of("10.0.0.1"))).isEqualTo("10.0.0.1");
    }
}
