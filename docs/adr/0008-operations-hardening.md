# ADR-0008: Operations hardening after the independent reviews

- Status: accepted
- Amended by: ADR-0009 (span export decided at run time, for the native image)
- Date: 2026-11-21

## Context and problem statement
The code, security and architecture reviews of 2026-11-21 (`docs/reviews/`) found gaps in
observability, secret handling, dispatcher robustness and local-lite defaults.

## Decision
- **OpenTelemetry**: `spring-boot-starter-opentelemetry` (Micrometer Tracing with the OTel
  bridge, OTLP). Sampling 1.0; span and metric export are **off** unless
  `OTEL_EXPORTER_OTLP_ENDPOINT` is set (Boot otherwise pushes to localhost:4318). An incoming
  `traceparent` is continued; each webhook delivery stores the trace id of its change and every
  attempt sends `traceparent` with a new span.
- **Secrets**: outside test mode the app refuses to start without `AFORO_SECRET_KEY`, except
  on an in-memory H2 database. Secrets are decrypted per delivery, so one bad row cannot stop
  the dispatcher.
- **Local-lite without test mode starts empty**: the seed (and its published demo password)
  loads only in test mode.
- **PostgreSQL** connections run `SET lock_timeout = '5s'`; a lock timeout answers
  `500 internal-error` with `Retry-After: 1` because the contract has no `503`.
- **Payloads** of the outbox and deliveries are stored as `text`, not `jsonb`, so the signed
  body is byte-identical on PostgreSQL and H2.
- **Dispatcher**: at most 4 claims per poll, the lease fences `complete()`, one 10 s deadline
  per attempt covering headers and body, DNS lookups bounded to 3 s, failures always recorded.
- **DNS pinning** (SSRF review F-05): not feasible with the JDK HttpClient, which has no
  pluggable resolver; connecting to the checked IP would break TLS hostname verification. The
  narrow rebinding window accepted in ADR-0006 remains.
- **Idempotency**: an in-progress claim holds a 30 s lease and a stale claim with the same body
  is taken over, so a crash never blocks a key for 24 h.

## Consequences
- Good: every review major is closed with a test; traces cross the webhook boundary.
- Bad: a deployment must provision `AFORO_SECRET_KEY`; lock timeouts are a generic 500 until
  the spec defines a retryable status.
