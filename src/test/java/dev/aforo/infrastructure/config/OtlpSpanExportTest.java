package dev.aforo.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** ADR-0009: the span exporter is chosen at run time, so the native image honours the endpoint too. */
class OtlpSpanExportTest {

    private final OtlpSpanExport config = new OtlpSpanExport();

    @Test
    void noEndpointGivesANoOpExporter() {
        assertThat(config.aforoOtlpSpanExporter(new MockEnvironment())).isNotInstanceOf(OtlpHttpSpanExporter.class);
        assertThat(OtlpSpanExport.tracesUrl(" ")).isNull();
    }

    @Test
    void anEndpointGivesAnOtlpHttpExporterOnTheTracesPath() {
        var env = new MockEnvironment().withProperty(OtlpSpanExport.ENDPOINT, "http://collector:4318/");
        var exporter = config.aforoOtlpSpanExporter(env);
        try {
            assertThat(exporter).isInstanceOf(OtlpHttpSpanExporter.class);
            assertThat(exporter.toString()).contains("http://collector:4318/v1/traces");
        } finally {
            exporter.shutdown();
        }
        assertThat(OtlpSpanExport.tracesUrl("http://jaeger:4318")).isEqualTo("http://jaeger:4318/v1/traces");
    }
}
