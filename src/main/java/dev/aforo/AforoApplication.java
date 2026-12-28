package dev.aforo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Aforo API entry point. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AforoApplication {

    /**
     * Starts the application, or with {@code migrate} applies the database migrations and exits 0
     * without opening the port (a failed migration exits 1). Used by a deployment's migration job.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        exitAfterMigrations(args);
        enableOtlpExport(System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT"));
        SpringApplication.run(AforoApplication.class, args);
    }

    /**
     * Flyway runs while the context is created; Spring's own exit on refresh stops the process
     * before the web server and the schedulers start (the image's AOT training uses the same exit).
     *
     * @param args command line arguments
     */
    static void exitAfterMigrations(String[] args) {
        if (args.length > 0 && "migrate".equals(args[0])) {
            System.setProperty("spring.context.exit", "onRefresh");
        }
    }

    /**
     * OTLP metric export is off unless {@code OTEL_EXPORTER_OTLP_ENDPOINT} is set (metrics then go
     * to {@code <endpoint>/v1/metrics}). Spans are exported by {@code OtlpSpanExport}, which reads
     * the same variable at run time so that the native image honours it too (ADR-0009).
     *
     * @param endpoint OTLP/HTTP endpoint or null
     */
    static void enableOtlpExport(String endpoint) {
        if (endpoint != null && !endpoint.isBlank()) {
            String base = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
            System.setProperty("management.otlp.metrics.export.enabled", "true");
            System.setProperty("management.otlp.metrics.export.url", base + "/v1/metrics");
        }
    }
}
