package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Architecture review F1: OTLP export is off unless OTEL_EXPORTER_OTLP_ENDPOINT is set. */
class AforoApplicationTest {

    private static final List<String> PROPERTIES = List.of("management.tracing.export.enabled",
            "management.otlp.metrics.export.enabled", "management.otlp.metrics.export.url",
            "management.opentelemetry.tracing.export.otlp.endpoint");

    @AfterEach
    void clear() {
        PROPERTIES.forEach(System::clearProperty);
    }

    @Test
    void exportStaysOffWithoutAnEndpoint() {
        AforoApplication.enableOtlpExport(null);
        AforoApplication.enableOtlpExport(" ");
        PROPERTIES.forEach(p -> assertThat(System.getProperty(p)).as(p).isNull());
    }

    @Test
    void anEndpointEnablesSpanAndMetricExport() {
        AforoApplication.enableOtlpExport("http://collector:4318/");
        assertThat(System.getProperty("management.tracing.export.enabled")).isEqualTo("true");
        assertThat(System.getProperty("management.opentelemetry.tracing.export.otlp.endpoint"))
                .isEqualTo("http://collector:4318/v1/traces");
        assertThat(System.getProperty("management.otlp.metrics.export.url")).isEqualTo("http://collector:4318/v1/metrics");
    }
}
