# Changelog

## [Unreleased]

## [1.2.1] — 2026-12-29

### Fixed
- `migrate` refuses an in-memory H2 database (the default URL) and exits 1 with a message: it used to
  report success after migrating a schema that was lost on exit, so a migration job without
  `SPRING_DATASOURCE_URL` let the deployment go on against an unmigrated database.
- `/readyz` reports the released version: 1.2.0 still answered `1.1.0`.

## [1.2.0] — 2026-12-27

### Added
- `migrate` command: `java -jar app.jar migrate` (or `migrate` as the container argument) applies the
  Flyway migrations and exits 0 without opening the port, for a deployment's migration job. Before, the
  argument was ignored and the job started the server and never ended.

## [1.1.0] — 2026-11-21

Follows the Aforo contract 2.0.0 (`r1-aforo-spec` tag `v2.0.0`, issue #3: uniform invitations,
RN-15). The API of this implementation changes (`addMember` answers `202`), hence a minor version.

### Changed
- `POST /orgs/{orgId}/members` (`addMember`) always answers `202` with an `Invitation`
  (`Location: /api/v1/orgs/{orgId}/invitations/{id}`, no `ETag`) for any email: known,
  unknown or already a member. It never reads the users table. A repeat while the invitation
  is pending returns it unchanged (same id and role, not audited). The 1.x answers `201
  Membership`, `404` for an unknown email and `409 member-exists` are gone, and so is the
  `membership.create` audit at add time; it writes `invitation.create` (actor: the owner).
- New rate-limit policy `invite`: 20 `addMember` requests per user per 600 s, counted on every
  request after the `user` limit whatever the outcome, listed with `user` in `RateLimit-Policy`
  and `RateLimit`; `429 rate-limited` with `Retry-After`. Each limiter window keeps its own
  length when expired windows are swept.
- Revoking a calendar token: any owner of the organization may revoke any of its tokens (spec
  2.0.0 erratum to #16). 1.0.1 answered `404` for a token created by another owner. The token
  row lock that makes concurrent revokes audit once stays.
- Spec pin `v2.0.0` (`.aforo-spec/`, `make spec`); embedded contract resynced (`/openapi.json`
  serves `info.version` 2.0.0); manifest `conformsTo: 2.x`.

### Added
- `GET /orgs/{orgId}/invitations` (owner, newest first, `?status=`, `expired` derived on the
  wire) and `DELETE /orgs/{orgId}/invitations/{invitationId}` (`204` and `invitation.revoke`
  for a pending one; `204` without audit when revoked or expired; `409 invalid-transition`
  when accepted; `404` unknown or foreign).
- `GET /me/invitations` (the caller's pending, unexpired invitations with `orgName`) and
  `POST /me/invitations/{invitationId}/accept` (`201 Membership` with `ETag` and `Location`;
  audited `invitation.accept` and `membership.create` with the invitee as actor; anything else
  `404`; an existing member `409 member-exists`).
- Table `invitations` (migration V5, H2 and PostgreSQL); `POST /__test__/reset` clears it and
  the `invite` counters; `POST /__test__/users` still creates memberships directly.

### Verified
- Aforo conformance suite 2.0.0, full profile on 993dac7: 379/379 (Hurl 63/63, security 148
  including `SEC-ENUM-01`, webhooks 6, race 5, Schemathesis 51 operations with 0 failures,
  Newman 106).
- 147 own tests, 94.4 % line coverage (gate 85 %); `make ci` green.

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
