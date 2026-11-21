# Changelog

## [1.0.0] — 2026-11-21

First release of the Aforo API in Java 25 / Spring Boot 4.2, the R1 pilot. Conforms to the
Aforo contract 1.0.0 (`r1-aforo-spec` tag `v1.0.0`).

### Added
- All 41 `/api/v1` operations and the operational and test-mode endpoints; rules RN-01..RN-14.
- Booking decisions under `SELECT … FOR UPDATE` on the event row with FIFO waitlist promotion
  in the same transaction (ADR-0001); in-repo race test with 500 virtual threads.
- Idempotency with a leased claim and the `201` recorded in the booking transaction; outbox
  and in-process webhook dispatcher with ordered delivery, retries, redelivery, SSRF policy and
  HMAC signatures (ADR-0006, ADR-0008).
- JWT ES256 (Nimbus) with JWKS, refresh rotation with family revocation, argon2id, tenant
  isolation and the role matrix through servlet filters and use-case checks (ADR-0005).
- Audit trail with JSON Patch, CSV export with injection escaping, signed revocable iCal feed.
- OpenTelemetry (export off unless configured), Micrometer Prometheus `/metrics`, `/readyz`
  with version and Flyway state.
- Flyway migrations for PostgreSQL 18 and H2 (local-lite).

### Verified
- Aforo conformance suite, full profile: 344/344 (Hurl 54/54, security 135, webhooks 5, race
  300 clients exact, Schemathesis 500 examples per operation with 0 failures, Newman 98).
- 125 own tests, 94.0 % line coverage (gate 85 %).

### Pending (see `docs/handoff/miguel-checklist.md`)
- Docker phase: PostgreSQL 18 runs, compose, images, ZAP, lock sampling, GHCR.
- Public visibility (commit author decision).
