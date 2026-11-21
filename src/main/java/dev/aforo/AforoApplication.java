package dev.aforo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Aforo API entry point. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AforoApplication {

    /**
     * Starts the application.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        enableOtlpExport(System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT"));
        SpringApplication.run(AforoApplication.class, args);
    }

    /**
     * OpenTelemetry export is off unless {@code OTEL_EXPORTER_OTLP_ENDPOINT} is set (spans then go
     * to {@code <endpoint>/v1/traces} and metrics to {@code <endpoint>/v1/metrics}).
     *
     * @param endpoint OTLP/HTTP endpoint or null
     */
    static void enableOtlpExport(String endpoint) {
        if (endpoint != null && !endpoint.isBlank()) {
            String base = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
            System.setProperty("management.tracing.export.enabled", "true");
            System.setProperty("management.otlp.metrics.export.enabled", "true");
            System.setProperty("management.otlp.metrics.export.url", base + "/v1/metrics");
            System.setProperty("management.opentelemetry.tracing.export.otlp.endpoint", base + "/v1/traces");
        }
    }
}
