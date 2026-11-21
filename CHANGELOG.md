# Changelog

## [1.0.1] — 2026-11-21

Follows the Aforo contract 1.1.0 (`r1-aforo-spec` tag `v1.1.0`, spec issues #7 and #15-#18).

### Changed
- #15: the iCal feed writes `DTSTART`/`DTEND` in UTC (`YYYYMMDDTHHMMSSZ`) with no `TZID`;
  1.0.0 wrote `TZID` without a `VTIMEZONE`.
- #16: revoking an already revoked calendar token answers `204` with no second audit entry
  (it was `404`); an unknown token, one of another organization or one created by another
  user answers `404`. The token row is locked so concurrent revokes audit once.
- #17: delivery `lastAttemptAt` and `nextAttemptAt` use the business clock (frozen in test
  mode); the dispatcher schedules on a new real-clock column `due_at` (migration V4).
- #18: an idempotent replay returns the recorded `Content-Language` with the recorded body
  (`idempotency_records.response_language`, migration V4); `Accept-Language` is ranked by `q`
  (RFC 9110 §12.5.4) instead of header order (ADR-0007).
- Spec pin `v1.1.0` (`.aforo-spec/`, `make spec`); embedded contract copies resynced.

### Unchanged, now pinned by tests
- #7: a `PATCH` of an event, venue or member that changes no field already kept `version`
  and the ETag, wrote no audit entry and emitted no webhook (`Spec11ApiTest`).

### Verified
- Aforo conformance suite 1.1.0, full profile on 790c7d5: 350/350 (Hurl 59/59, security 135,
  webhooks 6, race 5, Schemathesis 47 operations with 0 failures, Newman 98).
- 134 own tests, 94.2 % line coverage (gate 85 %); `make ci` green (386 checks).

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
