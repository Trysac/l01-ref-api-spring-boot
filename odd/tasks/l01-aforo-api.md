# L01 Aforo API in Java / Spring Boot

Objective: Implement the full Aforo contract 1.0.0 in Java 25 / Spring Boot 4 with pessimistic row locking, green on the shared conformance suite.
Branch: `main`
Delivery: direct merge to main after local `make ci` (protocol §2.1, no pull requests)
Runner: `make ci`

## Specs
Sources: `00a/01-planificacion/27b-portafolio-fichas/L01-ref-api-spring-boot.md` (piece), `R1-comun.md` (family), contract `r1-aforo-spec` tag `v1.0.0` (`contract/openapi.yaml`, `docs/spec.md`). Quoted verbatim where marked.
- S1 Repo per protocol §2 and wave 2 §2.3: `l01-ref-api-spring-boot`, MIT, private until §9; ports `20100–20199`.
- S2 Stack (verbatim): "Java 25 LTS · Spring Boot 4.0.x · Spring Security · Spring Data JPA/Hibernate 7 · PostgreSQL 18 · Flyway · Gradle 9" (latest stable wins: Spring Boot 4.2.0, Gradle 9.7.1; ADR).
- S3 Scope (verbatim): "Todas las operaciones y reglas RN-01…RN-14 de la común, sin recortes; outbox y despachador de webhooks en el mismo proceso con `@Scheduled` y bloqueo `SKIP LOCKED`; exportación CSV e iCal; OpenTelemetry (agente Java o starter de Spring); `/metrics` con Micrometer + Prometheus".
- S4 Concurrency (verbatim): "estrategia de concurrencia **pesimista**: `SELECT … FOR UPDATE` sobre la fila del evento", promotion FIFO in the same transaction.
- S5 Virtual threads: "`spring.threads.virtual.enabled=true`".
- S6 Data model: PostgreSQL 18, schema `aforo`, Flyway `V1__init.sql…`, partial unique index `(event_id, user_id) WHERE status IN ('confirmed','waitlisted')` (RN-02 in the database); JPA entities as classes, DTOs as records.
- S7 Errors with Spring `ProblemDetail` mapped to `problems.yaml`; ETag/If-Match; idempotency stored in the same transaction as the booking.
- S8 Layers `dev.aforo.{web,application,domain,infrastructure}` verified by ArchUnit (domain without Spring, web without JPA).
- S9 Tests (verbatim): "prueba de carrera propia con `ExecutorService` de virtual threads (500 hilos)"; JaCoCo ≥ 85 %.
- S10 Security: JWT ES256 own keys with JWKS, argon2id with the family parameters, tenant evaluator answering 404 for foreign resources.
- S11 Conformance (family §6): "100 % de Hurl, 0 fallos de Schemathesis, invariantes de carrera exactas, ZAP sin High, cobertura propia de líneas ≥ 85 %".
- S12 Pilot (verbatim): "abre issues en `r1-aforo-spec` por cada ambigüedad encontrada".
- S13 Manifest `aforo.impl.yaml` (r1-impl.v1), README EN/ES, ADRs: "Bloqueo pesimista frente a optimista", "Contrato primero con openapi-generator", "JVM frente a nativo".
- S14 Protocol obligations: devlog v1, seguimiento-v2, `portfolio.yaml`, local gates, §9.
- S15 Contract 1.1.0 (`r1-aforo-spec` tag `v1.1.0`, `docs/spec.md` RN-09, RN-12, RN-13, RN-14, §3.8): #7 a `PATCH` of an event, venue or member that changes no field keeps `version` and the ETag, writes no audit entry and emits no webhook; #15 `DTSTART`/`DTEND` in UTC, `YYYYMMDDTHHMMSSZ`, with no `TZID` and no `VTIMEZONE`; #16 "revoking an already revoked token answers `204` and writes no second audit entry; a token id that is unknown or belongs to another user → `404`"; #17 delivery `lastAttemptAt`/`nextAttemptAt` on the business clock, only the retry scheduling on real time; #18 a replay keeps its recorded `Content-Language`, `Accept-Language` ranked by `q` (RFC 9110 §12.5.4).
- S16 Contract 2.0.0 (`r1-aforo-spec` tag `v2.0.0`, `docs/spec.md` RN-15, RN-12, RN-13, §3.1, §3.5, §3.9; `docs/migration-2.0.md`): `addMember` "MUST always answer `202 Accepted` with an `Invitation`, whether or not the email has an account and whether or not it is already a member"; "The request path MUST NOT branch on account existence"; a repeat while pending returns the same invitation; `invite` limit "20 per 600 s"; owner list and idempotent revoke; `GET /api/v1/me/invitations` and accept (`201`, `404` for anything not pending and addressed to the caller, `409 member-exists`); audit `invitation.create`, `invitation.revoke`, `invitation.accept` + `membership.create`; reset clears invitations. Erratum to #16: "any `owner` of the organization may revoke any of its tokens, including one another owner created".

## Tasks
| ID | Task | Specs | Route | Status | Commit |
|---|---|---|---|---|---|
| T1 | Bootstrap repo, Gradle, tracking, devlog, ci runner, pinned spec checkout | S1, S2, S14 | inline | done | d4ab98d, d45f76f |
| T2 | Foundation: schema, entities, seed loader, clock, errors, test mode, health | S3, S6, S7, S8 | delegated | done (78 tests) | 8110b6f |
| T3 | Auth: register, login, refresh rotation, JWKS, argon2id, rate limits | S10 | delegated | done | 8110b6f |
| T4 | Orgs, members, venues, events with ETag and RBAC | S3, S7, S10 | delegated | done | 8110b6f |
| T5 | Bookings: FOR UPDATE, idempotency, waitlist, promotion, check-in, CSV | S3, S4, S9 | delegated | done (500-thread race exact) | c9d853f |
| T6 | Outbox and webhooks (SKIP LOCKED), audit, iCal, metrics | S3 | delegated | done (105 tests, 94.2 % lines) | c9d853f |
| T7 | Conformance green (fast and full) and spec issues | S11, S12 | inline | done (344/344 full, issues #1-#18) | f36503b |
| T8 | README EN/ES, ADRs, manifest, reviews, release | S13, S14 | inline | done (tag v1.0.0) | 3257777, ecef99b, e37bc93 |
| T9 | Decide commit author email and local-path history, then make the repository public | S1 | user | needs-miguel (docs/handoff/miguel-checklist.md item 2) | |
| T10 | Review ADRs tagged revisable-por-miguel (0002-0005, 0007) | S13 | user | needs-miguel (accept or change each ADR) | |
| T11 | Follow contract 1.1.0: #15, #16, #17, #18 change; #7 already compliant, pinned by tests; spec pin, docs, result | S15 | inline | done (RED then GREEN; 134 tests; make ci green; full 350/350 on 790c7d5; tag v1.0.1) | 790c7d5 |
| T12 | Follow contract 2.0.0: uniform invitations (RN-15), `invite` limit, four new operations, migration V5; revert the #16 per-user check (erratum); spec pin, docs, result | S16 | inline | done (RED 14 tests then GREEN; 147 tests; make ci green; full 379/379 on 993dac7; tag v1.1.0) | 993dac7 |

## Log
- L1 (2026-11-20) Request (portfolio manager, relaying Miguel's decision), verbatim: "Siguiente en tu línea: L01 · Aforo API · Java / Spring Boot (piloto R1). Trabaja en una carpeta y un repo nuevos, sin tocar r1-aforo-spec salvo para leerlo como contrato. [...] Mismas reglas: autonomía total, sin Docker (Postgres real va a docker-phase), devlog nuevo desde el primer minuto, merge directo a main con validación local, Gradle con --max-workers=2 --no-daemon. Avísame al crear el repo y al cumplir el §9."
- L2 (2026-11-20) Toolchain: JDK Corretto 25.0.3 already in `~/.jdks` (used through JAVA_HOME and `org.gradle.java.installations.paths`, nothing installed globally); Gradle 9.7.1 from the local wrapper cache; spec consumed from a local clone pinned to `v1.0.0` in `.aforo-spec/` (git-ignored), so r1-aforo-spec is only read.
- L3 (2026-11-20) Part A done (8110b6f): 78 tests, 16/54 Hurl. Pilot duty: issues Trysac/r1-aforo-spec#1-#11 filed. Part B delegated to the same writer.
- L4 (2026-11-21) Part B done (c9d853f). Full conformance 344/344 (race 50/25/225 exact, Schemathesis 500 examples, Newman 98). Independent reviews running.
- L5 (2026-11-21) Three reviews resolved (docs/reviews/2026-11-21-resolution.md); make ci 371 tests green; full conformance 344/344 after the fixes. Released v1.0.0. Deviation: work was committed straight to main (no feat/* branches); next pieces use branches.
- L6 (2026-11-21) Brief from the R1 manager session: bring L01 to spec 1.1.0 on `feat/spec-1.1` (#15, #16, #17, #18 change; #7 expected compliant), tag the next patch. Identity kept as recorded in git config (Miguel). RED observed for #15-#18 (7 failing tests), #7 already green. #16 follows the normative text: an owner revoking a token created by another owner gets `404` (the oracle only checks the organization). #17 splits the wire times (business clock) from a new real-clock `due_at`; #18 stores `response_language` (migration V4). Full suite on the working tree before the commit: 350/350.
- L7 (2026-11-21) Feature committed (790c7d5). `make ci` green (386 checks, 94.2 % lines); full suite 350/350 on 790c7d5 (acceptance 59, security 135, webhooks 6, race 5, contract 47, newman 98); `results/L01/2026-11-21.json` regenerated from that evidence with the spec's `conformance_from_summary`. Released v1.0.1.
- L8 (2026-11-21) Brief from the R1 manager session: bring L01 to spec 2.0.0 on `feat/spec-2.0` (issue #3, uniform invitations RN-15) and revert the 1.0.1 per-user check on calendar-token revoke (spec 2.0.0 erratum to #16: tokens belong to the organization), tag `v1.1.0`. RED observed (14 failing tests in Spec20ApiTest, Spec11ApiTest, OrgMemberApiTest, ReviewFixesApiTest, FixedWindowRateLimiterTest), then GREEN. The first `make ci` failed one Hurl case (`172`): the `membership.create` audit of an acceptance must use the user id as `resourceId` (the membership is addressed as `/members/{userId}`); fixed and pinned. The 1.x `membership.update`/`membership.delete` audits keep the membership row id (unchanged, not covered by the suite).
- L9 (2026-11-21) Feature committed (993dac7). Full suite 379/379 (acceptance 63, security 148 with SEC-ENUM-01, webhooks 6, race 5, contract 51, newman 106); `results/L01/2026-11-21.json` regenerated from that evidence with the spec's `conformance_from_summary` (specVersion 2.0.0). Released v1.1.0.
