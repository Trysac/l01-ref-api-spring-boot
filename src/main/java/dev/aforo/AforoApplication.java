package dev.aforo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;

/** Aforo API entry point. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AforoApplication {

    /**
     * Starts the application, or with {@code migrate} applies the database migrations and exits 0
     * without opening the port (a failed migration exits 1). Used by a deployment's migration job, so
     * it refuses an in-memory database: nothing it migrated there would outlive the process.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        exitAfterMigrations(args);
        enableOtlpExport(System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT"));
        SpringApplication application = new SpringApplication(AforoApplication.class);
        if (isMigrate(args)) {
            application.addListeners((ApplicationListener<ApplicationEnvironmentPreparedEvent>)
                    event -> requirePersistentDatabase(event.getEnvironment()));
        }
        application.run(args);
    }

    /**
     * Flyway runs while the context is created; Spring's own exit on refresh stops the process
     * before the web server and the schedulers start (the image's AOT training uses the same exit).
     *
     * @param args command line arguments
     */
    static void exitAfterMigrations(String[] args) {
        if (isMigrate(args)) {
            System.setProperty("spring.context.exit", "onRefresh");
        }
    }

    private static boolean isMigrate(String[] args) {
        return args.length > 0 && "migrate".equals(args[0]);
    }

    /**
     * Fails when the database Flyway would migrate lives only as long as this process: an
     * in-memory H2 URL (the local-lite default) or no URL at all (Boot then embeds one).
     *
     * @param environment resolved configuration
     */
    static void requirePersistentDatabase(Environment environment) {
        String url = environment.getProperty("spring.flyway.url",
                environment.getProperty("spring.datasource.url", ""));
        if (url.isBlank() || url.startsWith("jdbc:h2:mem:")) {
            throw new IllegalStateException("migrate needs a persistent database, but the configured one is "
                    + "in memory and its schema would be lost on exit: set SPRING_DATASOURCE_URL (with "
                    + "SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD) to the database to migrate");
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
