package dev.aforo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Architecture review F1: OTLP metric export is off unless OTEL_EXPORTER_OTLP_ENDPOINT is set. */
class AforoApplicationTest {

    private static final List<String> PROPERTIES = List.of("management.tracing.export.enabled",
            "management.otlp.metrics.export.enabled", "management.otlp.metrics.export.url",
            "management.opentelemetry.tracing.export.otlp.endpoint", "spring.context.exit");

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
    void anEndpointEnablesMetricExportAndLeavesSpansToOtlpSpanExport() {
        AforoApplication.enableOtlpExport("http://collector:4318/");
        // ADR-0009: Boot's span exporter stays off (OtlpSpanExport exports spans), no double export.
        assertThat(System.getProperty("management.tracing.export.enabled")).isNull();
        assertThat(System.getProperty("management.opentelemetry.tracing.export.otlp.endpoint")).isNull();
        assertThat(System.getProperty("management.otlp.metrics.export.enabled")).isEqualTo("true");
        assertThat(System.getProperty("management.otlp.metrics.export.url")).isEqualTo("http://collector:4318/v1/metrics");
    }

    @Test
    void onlyTheMigrateCommandExitsAfterTheMigrations() {
        AforoApplication.exitAfterMigrations(new String[0]);
        AforoApplication.exitAfterMigrations(new String[] {"--server.port=0"});
        assertThat(System.getProperty("spring.context.exit")).isNull();
        AforoApplication.exitAfterMigrations(new String[] {"migrate"});
        assertThat(System.getProperty("spring.context.exit")).isEqualTo("onRefresh");
    }
}
