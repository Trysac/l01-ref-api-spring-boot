# ADR-0009: OTLP span export decided at run time (native image)

- Status: accepted
- Date: 2026-12-21
- Amends: ADR-0008 (OpenTelemetry bullet)

## Context and problem statement
ADR-0008 turned span export on by setting Spring Boot properties in `main` when
`OTEL_EXPORTER_OTLP_ENDPOINT` is set. Boot's OTLP span exporter beans are guarded by conditions
(`management.tracing.export.enabled`, the endpoint property). In a GraalVM native image those
conditions are evaluated once, at AOT time, on the build machine. `processAot` of the native build
registered `OtlpTracingConfigurations$ConnectionDetails` but no exporter bean, so the native image
could never export spans, whatever the container's environment said (docs/docker-phase.md D3 listed
it as "not checked").

## Decision drivers
- One behaviour for the JVM and the native image, chosen by the environment of the container.
- No double export on the JVM; no export at all when no endpoint is set.

## Considered options
1. Bake the endpoint at build time (set the variable for `processAot`): the image then always
   exports to the endpoint it was built with; a runtime change needs a rebuild.
2. Our own `SpanExporter` bean, always registered, that reads the variable when the context starts:
   an OTLP/HTTP exporter to `<endpoint>/v1/traces`, or a no-op without an endpoint. Boot's own span
   exporter stays off.

## Decision
Option 2 (`OtlpSpanExport`). Boot's tracing auto-configuration collects every `SpanExporter` bean
into its span processor without a build-time condition, so the bean works in both images. Metric
export (Micrometer OTLP registry) is still switched in `main` and therefore stays JVM-only.

## Consequences
- Good: the native image exports spans when the endpoint is set (verified against Jaeger, see
  docs/docker-phase.md); the JVM keeps exactly one span exporter.
- Bad: with no endpoint the span processor still runs with a no-op exporter (spans were already
  created at sampling 1.0). Native metric export is still not available.

## Validation
`OtlpSpanExportTest`, `AforoApplicationTest`; Jaeger query API lists service `aforo-l01` for both the
JVM and the native compose stacks.
