# Review resolution — 2026-11-21

Three independent reviews (code, security, architecture + spec) of the code as of `c9d853f`.
Reports are kept unchanged next to this file. Fixes landed after `72051ea` (see git log);
conformance after the fixes: fast profile 246/246, full profile in `evidence/`.

Legend: **fixed** (with a test), **accepted** (documented), **docker-phase**, **needs-miguel**.

## Code review
| ID | Resolution |
|---|---|
| M1 | fixed: 30 s processing lease, takeover of stale claims, release on the 409 path (`IdempotencyStoreTest`) |
| M2 | fixed: 4 claims per poll, lease-fenced `complete()` (`ReviewUnitTest.aResultWithALostLeaseIsDropped`) |
| M3 | fixed: per-delivery decrypt, attempt always recorded (`WebhookApiTest.aBrokenDeliveryCountsAsFailedAndDoesNotBlockOthers`) |
| M4 | docker-phase: PostgreSQL path (D1, D2) |
| m1 | fixed: payloads as text (ADR-0008) |
| m2 | fixed: role re-read after the org lock (no deterministic test) |
| m3, m4 | fixed: waitlist and subscriptions loaded once (`ReviewFixesApiTest.cascadeAuditsTheWaitlistPositionsHeldBeforeTheChange`, RED observed) |
| m5 | fixed: PostgreSQL `lock_timeout` 5 s; 500 with `Retry-After` (no 503 in the contract) |
| m6 | fixed: only the named unique violation maps to 409 (`concurrentAddsOfOneMemberAnswerMemberExists`) |
| m7 | fixed: one 10 s deadline per attempt, DNS 3 s (`WebhookDeadlineTest`) |
| m8 | fixed: pending index (V3 migration) |
| a1, a2, a8 | fixed |
| a3 | accepted: JPA entities and Spring Data ports live in `application` (pragmatic hexagonal, ArchUnit keeps domain and web clean) |
| a4 | fixed in ADR-0001 wording: the version column feeds ETags, it is not `@Version` optimistic locking |
| a5, a6, a7 | accepted for 1.0 |

## Security review
| ID | Resolution |
|---|---|
| F-01 | fixed (code m7) |
| F-02 | fixed: start refused without `AFORO_SECRET_KEY` outside test mode / in-memory H2 |
| F-03 | fixed: `no-store` on secret and calendar-token responses |
| F-04 | fixed: no seeding outside test mode |
| F-05 | fixed for 6to4, Teredo and other tunnel ranges; DNS pinning not feasible (ADR-0008) |
| F-06 | fixed: scheme and host only in logs |
| F-07 | needs-miguel: commit author email; local user paths in early commits (checklist item 2) |
| A-01..A-10 | accepted for 1.0; dependency scanning and Trivy in the Docker phase (D3) |

## Architecture and spec review
| ID | Resolution |
|---|---|
| F1 | fixed: OpenTelemetry (ADR-0008) |
| F2 | fixed: full run evidenced (`evidence/2026-11-21/conformance-L01.json`, 344/344) |
| F3 | fixed: tracking updated |
| F4 | fixed: `make seed`, `make bench`; `up` documented as local-lite until compose (D2) |
| F5, F6 | fixed: ADR-0007 |
| F7 | fixed (code M1) |
| F8 | accepted: family env vars `AFORO_DB_URL`, `AFORO_JWT_PRIVATE_KEY_FILE`, `AFORO_WEBHOOK_SECRET_KEY` map onto Spring properties in the Docker phase (D2); JWT key is per process by design for 1.0 |
| F9 | fixed: `/readyz` reports version and Flyway state |
| F10 | accepted: on JDK 25 `synchronized` no longer pins carrier threads (JEP 491); no pinning check needed |
| F11 | fixed: README EN/ES |
| F12, F14, F15 | accepted for 1.0 (roadmap: pure domain functions for RN-03/RN-06, HTTP race on PostgreSQL in D6, PIT/Spotless/Error Prone) |
| F13 | fixed: web no longer depends on infrastructure (new ArchUnit rule) |
