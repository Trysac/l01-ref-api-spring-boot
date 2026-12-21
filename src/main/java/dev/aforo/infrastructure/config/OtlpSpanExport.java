package dev.aforo.infrastructure.config;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * OTLP/HTTP span export decided at run time (ADR-0009). Spring Boot's own OTLP exporter beans sit
 * behind conditions on {@code management.tracing.export.enabled} and the endpoint property; in a
 * GraalVM native image those conditions are evaluated once, at AOT time, so the image never
 * exported spans whatever the container's environment said. This bean always exists and reads
 * {@code OTEL_EXPORTER_OTLP_ENDPOINT} when the context starts: spans go to
 * {@code <endpoint>/v1/traces}, and without an endpoint the exporter is a no-op.
 */
@Configuration(proxyBeanMethods = false)
public class OtlpSpanExport {

    static final String ENDPOINT = "OTEL_EXPORTER_OTLP_ENDPOINT";

    /**
     * Span exporter for the OpenTelemetry SDK that Spring Boot configures.
     *
     * @param environment the environment (reads {@value #ENDPOINT})
     * @return an OTLP/HTTP exporter, or a no-op exporter when no endpoint is set
     */
    @Bean
    SpanExporter aforoOtlpSpanExporter(Environment environment) {
        String traces = tracesUrl(environment.getProperty(ENDPOINT));
        return traces == null ? SpanExporter.composite() : OtlpHttpSpanExporter.builder().setEndpoint(traces).build();
    }

    /**
     * Traces URL for an OTLP/HTTP base endpoint.
     *
     * @param endpoint base endpoint such as {@code http://jaeger:4318}, or null
     * @return {@code <endpoint>/v1/traces}, or null when the endpoint is blank
     */
    static String tracesUrl(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return null;
        }
        String base = endpoint.strip();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/v1/traces";
    }
}
