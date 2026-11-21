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
    void traceIdComesFromAValidTraceparent() {
        assertThat(CorrelationFilter.traceId("00-abcdefabcdefabcdefabcdefabcdef12-1234567890abcdef-01"))
                .isEqualTo("abcdefabcdefabcdefabcdefabcdef12");
        assertThat(CorrelationFilter.traceId("00-00000000000000000000000000000000-1234567890abcdef-01"))
                .matches("^[0-9a-f]{32}$").isNotEqualTo("0".repeat(32));
        assertThat(CorrelationFilter.traceId(null)).matches("^[0-9a-f]{32}$");
    }

    @Test
    void forwardedForIsTrustedOnlyFromConfiguredProxies() {
        assertThat(ClientAddress.resolve("10.0.0.1", "203.0.113.9", Set.of())).isEqualTo("10.0.0.1");
        assertThat(ClientAddress.resolve("10.0.0.1", "203.0.113.9, 10.0.0.2", Set.of("10.0.0.1", "10.0.0.2")))
                .isEqualTo("203.0.113.9");
        assertThat(ClientAddress.resolve("10.0.0.1", null, Set.of("10.0.0.1"))).isEqualTo("10.0.0.1");
    }
}
