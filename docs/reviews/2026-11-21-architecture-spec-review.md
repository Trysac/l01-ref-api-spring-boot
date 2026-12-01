# Architecture and specification review: L01 Aforo API (Spring Boot)

- Date: 2026-11-21
- Reviewer: independent architect (read-only review, no app start, no Docker)
- Baseline: `main` at `f36503b`; last local gate `make ci` on `499d025` (success, 351 tests, conformance fast 246/246)

## Scope

Requirements read: piece sheet `private requirements sheet L01-ref-api-spring-boot.md` (L01), family sheet
`R1-comun.md` §2-6 and §9 (R1), feature document `odd/tasks/l01-aforo-api.md` S1-S14, contract
`.aforo-spec/` v1.0.0 (`docs/spec.md`, `contract/openapi.yaml`, `contract/schemas/r1-impl.v1.json`).
Implementation read: `docs/adr/0001-0006`, `aforo.impl.yaml`, `odd/tasks/docker-phase.md`, `CLAUDE.md`,
`STATE.md`, `build.gradle.kts`, `Makefile`, `scripts/run_ci.py`, `application.yaml`, both migration folders,
and the packages under `src/main/java/dev/aforo/**` (targeted reads).

Evidence produced during the review (read-only):
- `aforo.impl.yaml` validated with `jsonschema` (Draft 2020-12) against `r1-impl.v1.json`: **VALID**.
- JaCoCo `build/reports/jacoco/test/jacocoTestReport.xml` (2026-11-21 00:22): LINE 2524 covered / 154 missed = **94.3 %**.
- `reports/conformance/junit-*.xml`: acceptance 54/54, contract 47/47, security 135/135, race 5/5, webhooks 5/5, all from the **fast** profile. `reports/make-e2e.log` is empty (0 bytes): no evidence of the full profile.

## Compliance matrix

Legend: met / partial / missing. "ADR" names the decision record that covers a deviation; "none" means the deviation is undocumented.

### Feature document S1-S14

| Spec | Status | Evidence | ADR |
|---|---|---|---|
| S1 repo, MIT, ports 20100-20199 | met | `LICENSE`; `Makefile` run on 20180; `CLAUDE.md` ports | - |
| S2 stack | met (with documented deviations) | `build.gradle.kts:5` Boot 4.2.0, `:13` Java 25; Gradle 9.7.1 wrapper; no Spring Security (see S10) | ADR-0004 (versions), ADR-0005 (no Spring Security) |
| S3 scope: RN-01..RN-14, outbox + `@Scheduled` + `SKIP LOCKED`, CSV/iCal, OTel, `/metrics` | partial | RN and outbox met (see sheet table); `/metrics` at `OperationalController.java:54`; **OpenTelemetry absent** (no dependency in `build.gradle.kts:24-41`, no agent, no `OTEL_*` handling) | none |
| S4 `FOR UPDATE` on the event row, FIFO promotion in same tx | met | `EventRepository.java:30-32`; `BookingService.java:144,162` (lock inside the booking tx), `:267-290` (cancel locks then promotes); `Promotions.java:47` `Propagation.MANDATORY` | ADR-0001 |
| S5 virtual threads | met (pinning check missing) | `application.yaml:9-11`; no `jdk.tracePinnedThreads`/u506 check in build (sheet L01 §3) | none |
| S6 data model | partial | PG schema via Flyway `schemas: aforo` (`application.yaml:22-24`); partial unique index `postgresql/V1__init.sql:89-90`; H2 has none (`h2/V1__init.sql:5`); `events.seats_taken` and `bookings.waitlist_position` from sheet §4 replaced by derived counters (`EventCounters.java`) | ADR-0004 (H2); none for derived counters |
| S7 ProblemDetail + problems.yaml, ETag/If-Match, idempotency in booking tx | partial | catalog mapping met (`ProblemWriter.java:36-44`); Spring `ProblemDetail` **not used** (`application.yaml:44-46` disables it, custom writer); ETag/If-Match met (`Preconditions.java:27-46`, `Wire.java:84-98`); 201 recorded inside the booking tx (`BookingService.java:188`) | none for ProblemDetail; ADR-0006 for idempotency |
| S8 layers verified by ArchUnit | met (literal) | `ArchitectureTest.java:23-54`; see hexagonal findings | - |
| S9 race test 500 virtual threads; JaCoCo >= 85 % | met | `BookingRaceTest.java:31-32,72-90,92-106`; coverage 94.3 %; gate `run_ci.py:32` runs `jacocoTestCoverageVerification` (0.85, `build.gradle.kts:66-76`) | - |
| S10 JWT ES256 + JWKS, argon2id family params, tenant 404 | met | `JwtAccessTokens.java:28-29,49,83`; `Argon2PasswordHasher.java:14,19`; `TenantAccess` + security suite 135/135 | ADR-0005 |
| S11 conformance (100 % Hurl, 0 Schemathesis, race, ZAP, coverage) | partial | fast profile green; full profile (`make e2e`) no evidence; ZAP deferred (docker-phase D4) | docker-phase D4 |
| S12 pilot issues on r1-aforo-spec | met (claimed) | feature doc L3 (#1-#11), ADR-0006 cites #13, #14; not verified remotely in this review | - |
| S13 manifest, README EN/ES, ADRs | partial | manifest valid; **no `README.md`/`README.es.md`** at root; ADR titles: 0001 matches, 0002 is "hand-written controllers" (deviation), 0003 matches | ADR-0002 |
| S14 protocol (devlog, seguimiento-v2, portfolio.yaml, gates) | partial | devlog present, `make ci` gate; **`STATE.md` and `odd/tasks/l01-aforo-api.md` stale**: STATE "Next step: Foundation (T2)" and T5 in-progress / T6 pending although `c9d853f` delivered part B | - |

### Sheet items (L01 and R1)

| Item | Status | Evidence | ADR |
|---|---|---|---|
| Java 25 LTS | met | `build.gradle.kts:13`, manifest `25.0.3` | ADR-0004 |
| Spring Boot 4.0.x | deviation (4.2.0) | `build.gradle.kts:5` | ADR-0004 |
| Spring Security | deviation (servlet filters) | `web/filter/*` | ADR-0005 |
| Spring Data JPA / Hibernate 7 | met | `spring-boot-starter-data-jpa` | - |
| PostgreSQL 18 | partial (declared, not run) | `postgresql/V1__init.sql:1`; runtime is H2 | ADR-0004, docker-phase D1/D2 |
| Flyway, vendor folders | met | `application.yaml:21`, both `V1`/`V2` folders | ADR-0004 |
| RN-01 | met | `EventRules.java` `isBookable`; `BookingService.java:164` | - |
| RN-02 | met (app) / partial (DB on PG only) | `BookingService.java:167` under lock; index PG only | ADR-0001, ADR-0004 |
| RN-03 | met | `BookingService.java:172-179`; `EventRules.waitlistCapacity` | - |
| RN-04 | met | race test 50/25/425; conformance race 5/5 (fast) | ADR-0001 |
| RN-05 | met | `JdbcIdempotencyStore.java:41-64`; `BookingService.java:129-148` | ADR-0006 |
| RN-06 | met | `Promotions.java:47-75` (FIFO by `seq`, first that fits) | ADR-0001 |
| RN-07, RN-08 | met | `BookingService.java:276-280`, `:302-319` | - |
| RN-09 | met | `EventService.java:166-200`, `Preconditions.java` | - |
| RN-10 | met | `BookingEventHooks.java` (per-booking cancel + webhooks) | - |
| RN-11 | met | `TenantAccess::notFound`; security suite | ADR-0005 |
| RN-12 | met | `audit.record(...)` in every mutation | - |
| RN-13 | met | `AttendeeCsv.java`, `CalendarService.java`, `CalendarTokens.java` | - |
| RN-14 | met | `ProblemWriter.java` es/en titles | - |
| `FOR UPDATE` only on the event row, FIFO in same tx | met | see S4 | ADR-0001 |
| Virtual threads | met | see S5 | - |
| Partial unique index | met on PG, absent on H2 | see S6 | ADR-0004 |
| ProblemDetail mapped to problems.yaml | partial (catalog yes, Spring `ProblemDetail` no) | see S7 | none |
| ETag/If-Match "con un HandlerInterceptor" | met by other means (use-case `Preconditions`) | `Preconditions.java` | ADR-0005 (precedence) |
| Idempotency stored in booking tx | met for 201; 409 recorded after commit | `BookingService.java:188`; `BookingController.java:50-53` | ADR-0006 |
| ArchUnit "dominio sin Spring, web sin JPA" | met | `ArchitectureTest.java:24-39` | - |
| Race test 500 virtual threads | met (service level, H2) | `BookingRaceTest.java` | - |
| JaCoCo >= 85 % | met (94.3 %) | JaCoCo XML | - |
| OpenTelemetry | missing | no dependency/agent | none |
| Micrometer + Prometheus `/metrics` | met (default meters only) | `build.gradle.kts:31`, `OperationalController.java:54-58` | - |
| `@ConfigurationProperties` typed config | met (u505 docs missing) | `AforoProperties.java:15-16` | - |
| Health extended (version, Flyway, connectivity, u605) | partial | `/readyz` checks DB + startup only (`OperationalController.java:41-52`) | none |
| Outbox + `@Scheduled` + `SKIP LOCKED` | met in code, unverified on PG | `WebhookDispatcher.java:95,147-158` (`lockClause`) | ADR-0006 |
| `aforo.impl.yaml` valid r1-impl.v1 | met (schema) / partial (commands) | validator VALID; `up` needs missing `compose.yaml`, `seed: make run`, no `make seed`/`make bench` targets | none |
| Family env vars (`AFORO_DB_URL`, `AFORO_JWT_PRIVATE_KEY_FILE`, `AFORO_WEBHOOK_SECRET_KEY`, `OTEL_EXPORTER_OTLP_ENDPOINT`) | missing | `application.yaml:1-2,59-63` uses `SPRING_DATASOURCE_URL`, `AFORO_SECRET_KEY`; JWT key ephemeral (`JwtAccessTokens.java:28`) | none |
| README EN/ES (R1 §9) | missing | no files at repo root | tracked as T8 |
| Quality extras of sheet §7 (PIT 70 %, Spotless, Error Prone) | missing | none in `build.gradle.kts` | none |

## Findings

| # | Severity | Finding | Evidence | Fix |
|---|---|---|---|---|
| F1 | major | OpenTelemetry is required by S3 and the sheet (L01 §2, R1 §1) but there is no OTel starter, agent, exporter or `OTEL_EXPORTER_OTLP_ENDPOINT` handling; `traceparent` is only parsed into a log/MDC `traceId` and never propagated on outgoing webhook calls. Not tracked in any task and no ADR. | `build.gradle.kts:24-41`; `CorrelationFilter.java:37-44`; T6 says "metrics" only | Add `spring-boot-starter-opentelemetry` (or Micrometer Tracing + OTLP bridge), reuse the incoming trace context instead of the hand parser, propagate `traceparent` in `WebhookDispatcher`; add a task (exporter verification against Jaeger goes to docker-phase D2). |
| F2 | major | Full conformance (S11) is not evidenced: only the fast profile ran; `make-e2e.log` is empty. The 300-client race, 500 Schemathesis examples and Newman are the acceptance criterion of R1 §6. | `reports/make-e2e.log` 0 bytes; `run_ci.py:37-38` | Run `make e2e` before closing T7 and keep the JUnit outputs as evidence. |
| F3 | major | Tracking is stale against the code: `STATE.md` says phase F1 / next step T2; the feature document shows T5 in-progress and T6 pending with no commit although `c9d853f` delivered both. Violates `CLAUDE.md` ("update them in the same commit that changes the state") and S14. | `STATE.md` "Next step"; `odd/tasks/l01-aforo-api.md:32-33`; `git log` | Update T5/T6 rows with `c9d853f`, STATE next step to T7/T8, Log entry with the 246/246 fast result. |
| F4 | major | `aforo.impl.yaml` is schema-valid but its commands are not all runnable: `up: docker compose up -d --wait` has no `compose.yaml`; `seed: make run` is not a seed step; the family interface names `make seed`/`make conformance`/`make bench`, and `make conformance` here needs `TARGET`/`NON_TEST`. The hub reads this file. | `aforo.impl.yaml:19-24`; `Makefile` targets; R1 §4 | Add `make seed` and `make bench` aliases, make `make conformance` default to 127.0.0.1:20180/20181, and mark `up` as docker-phase until D2 lands (or point it to a local-lite command meanwhile). |
| F5 | minor | Undocumented deviation: Spring `ProblemDetail` is disabled and replaced by a custom `ProblemWriter`. Sound (byte-exact replay of recorded 409s, exact precedence), but the sheet names `ProblemDetail` explicitly. | `application.yaml:44-46`; `ProblemWriter.java:21-27` | Add a short ADR (or a section in ADR-0005/0006) stating why. |
| F6 | minor | Undocumented deviation from the sheet data model: no `events.seats_taken` / `bookings.waitlist_position` columns; counters are aggregated from `bookings` under the lock on every booking. Correct by construction, but each booking costs an aggregate over the event's bookings while holding the hot row lock. | `postgresql/V1__init.sql:52-87`; `EventCounters.java`; `BookingService.java:170` | Record the choice in ADR-0001 and measure lock hold time under the 300-client race on PG (D2); keep the index `bookings_event_idx (event_id, status, seq)`. |
| F7 | minor | Idempotency claim is committed in its own transaction (`REQUIRES_NEW`) before the booking transaction; a crash between claim and completion, or between the 409 render and `recordRejection`, leaves the key `in_progress` until the 24 h TTL, so the client receives `409 idempotency-in-progress` for a day. | `JdbcIdempotencyStore.java:41-64`; `BookingService.java:129-148,157-159`; `BookingController.java:50-53` | Treat `in_progress` older than a short lease (for example 60 s, like the webhook lease) as reclaimable; add a unit test. |
| F8 | minor | Family env vars are not honoured (`AFORO_DB_URL`, `AFORO_JWT_PRIVATE_KEY_FILE`, `AFORO_WEBHOOK_SECRET_KEY`); the JWT key is ephemeral, so a restart invalidates every token and two instances cannot share tokens. | `application.yaml:1-2,59-63`; `JwtAccessTokens.java:28` | Map the standard names in `application.yaml` and load the key from a file when set; needed before D2. |
| F9 | minor | `/readyz` reports DB and startup only; sheet §3 asks for version and Flyway migrations (u605). | `OperationalController.java:41-52` | Add build version and Flyway current version to the body (contract permitting extra fields). |
| F10 | minor | Sheet §3 "u506 detects pinning in tests and fails the build" is absent. | `build.gradle.kts:48-56` | Add `-Djdk.tracePinnedThreads=full` (or JFR `jdk.VirtualThreadPinned`) to the race test and fail on output. |
| F11 | minor | README EN/ES missing (R1 §9, S13). Tracked as T8. | repo root | Write with the fixed R1 §9 structure; include the deviations table. |
| F12 | advisory | Hexagonal integrity is thin (see section below). ArchUnit rules hold, but the domain is 190 lines of enums and pure functions; Event/Booking live as JPA entities in `application.model`, and ports are Spring Data `JpaRepository` interfaces. | `domain/*.java`; `application/port/EventRepository.java:1-13`; `port/package-info.java` | See "Hexagonal integrity" recommendations. |
| F13 | advisory | ArchUnit does not check `web -> infrastructure` (8 imports: `ContractDocument`, `AforoRuntime`, `JwtAccessTokens`) nor `application -> jakarta.persistence` outside `model`/`port` (`EntityManager` in 4 application classes). The sheet diagram has web talking only to application. | `web/WebConfig.java:5-6`, `web/api/OperationalController.java:4-5`, `web/filter/AuthFilter.java:7-8`, `web/filter/RoutingFilter.java:4-5` | Move the needed interfaces to `application.port` (or a `web`-facing port) and add the two rules, so the drift is caught. |
| F14 | advisory | The in-repo race test calls `BookingService` directly on H2, not through HTTP, and H2 has no partial unique index; it proves the lock logic, not the PostgreSQL behaviour. | `BookingRaceTest.java:56-70`; `h2/V1__init.sql:5` | Tag a PG variant `docker` for D1 (Testcontainers) that also asserts the unique index rejects a forced duplicate. |
| F15 | advisory | Sheet §7 quality tools (PIT 70 %, Spotless, Error Prone) and Micrometer business meters (booking outcomes, lock wait) are absent; not in S1-S14, so not tracked. | `build.gradle.kts` | Decide explicitly (task or ADR "not in v1"). |

No blocker found: the business invariant, locking, idempotency and tenancy are implemented and green on the fast suite.

## Deviations: soundness

| Deviation | Sound? | Notes |
|---|---|---|
| No openapi-generator (ADR-0002) | yes | Sheet §13 names this exact plan B. The precedence argument (403/404 before 422) is correct for `@Valid` DTOs. The compensating route-vs-OpenAPI test is claimed in ADR-0002; keep it. |
| No Spring Security (ADR-0005) | yes, with cost | Exact 405/401/404/403 precedence is hard with the security filter chain. Cost: no `@PreAuthorize`; authorization is a convention every use case must follow. Mitigated by the 135-case security suite. |
| Spring Boot 4.2.0 instead of 4.0.x (ADR-0004) | yes | Wave-2 "latest stable wins" rule; manifest records the exact version. |
| JVM only, native deferred (ADR-0003) | yes | Sheet marks native as extra, not conformance. Tracked as D3. |
| H2 local-lite (ADR-0004) | yes for now | Imposed by the no-Docker phase. Every PostgreSQL-specific claim (partial index, `SKIP LOCKED`, `jsonb`, lock contention) stays unproven until D1/D2. |
| Undocumented | - | OpenTelemetry absent (F1), `ProblemDetail` replaced (F5), derived counters instead of `seats_taken` (F6), family env vars (F8), health extras (F9), pinning check (F10), PIT/Spotless/Error Prone (F15). |

## Hexagonal integrity

- **Is the domain independent?** Formally yes (`ArchitectureTest.java:24-27`: domain depends only on `java..`). Substantively, it holds only enums and stateless rule functions (`EventRules`, `MembershipRules`). The aggregates the sheet diagram places in `domain` ("Event, Booking, reglas RN") are JPA entities in `application.model`, and the capacity decision (RN-03) and FIFO promotion (RN-06) are coded in `BookingService.decide` and `Promotions.promote` against entities and repositories.
- **Ports.** `application.port` mixes real ports (`BusinessClock`, `IdempotencyStore`, `PasswordHasher`, `SecretCipher`, implemented in `infrastructure`) with Spring Data interfaces that extend `JpaRepository` and carry `@Lock`/`@Query`. The package-info states this openly. The consequence is that `application` depends on Spring Data, JPA and Spring transactions, and the concurrency strategy (`@Lock(PESSIMISTIC_WRITE)`) is an annotation on a port.
- **Maintainability risks.** (1) Rules are testable only with a Spring context or mocks of JPA repositories; pure unit tests cover only the small domain. (2) Swapping persistence (the sheet rejects jOOQ for v1, but twins will be compared) means touching application code. (3) Entities are mutable JPA classes shared between the write path and views (`Views.Booking.of(entity)`), so lazy-loading or N+1 issues surface in use cases (sheet asks u502 to fail on N+1; not present).
- **Faithful to the diagram?** Partially: layer names and the outbox worker match; web talks to infrastructure directly (F13); the "infrastructure: JPA -> port" arrow is realised by Spring-generated adapters, not by infrastructure code.
- **Recommendation (pragmatic, not a rewrite).** Keep JPA entities, but extract the booking decision into a pure domain function, for example `BookingDecision.decide(capacity, waitlistEnabled, seatsTaken, waitlistTaken, seats, alreadyActive, bookable) -> Confirmed | Waitlisted | Rejected(code)` and `Promotion.plan(free, waitlist) -> ids`, with exhaustive unit tests; the services keep locking and persistence. This makes the RN-03/RN-06 logic framework-free at low cost and matches the diagram's intent. Add the two ArchUnit rules of F13.

## Docker phase readiness

Tracked in `odd/tasks/docker-phase.md` D1-D4 (all `needs-miguel` with RAM estimates), mirrored in `STATE.md` "Waiting on Miguel". Gaps:

| Needed | State | Tracked? |
|---|---|---|
| `compose.yaml` (app + PostgreSQL 18) | absent | D2 |
| Webhook receiver u855 and Jaeger in compose (R1 §4) | absent | **no** (D2 names app + PG only) |
| Testcontainers dependencies (`org.testcontainers:postgresql`, `junit-jupiter`) | absent from `build.gradle.kts` | implicit in D1 |
| `@Tag("docker")` tests | 0 files; only the exclusion exists (`build.gradle.kts:50-52`) | D1 |
| PG verification of partial index, `FOR UPDATE`, `SKIP LOCKED` | not run | D2 |
| OCI image (`bootBuildImage`), Trivy, native | absent | D3 |
| GHCR publication of both images (sheet §9) | absent | **no** |
| Devcontainer for Codespaces (sheet §9) | absent | **no** |
| ZAP API scan | absent | D4 |
| Lock contention sampling `pg_stat_activity` (sheet §11) | absent | **no** |
| Family env vars for the compose stack (F8) | absent | **no** |
| OTel exporter to Jaeger (F1) | absent | **no** |

Fix: add D5 (receiver u855 + Jaeger + OTel exporter in compose), D6 (GHCR publish and devcontainer), D7 (lock contention metrics during the race), and a non-Docker task for F8 that can be done now.

## Verdict

**Conditionally compliant.** The core of the piece is sound and well evidenced: pessimistic lock on the event row with FIFO promotion in the same transaction, idempotency recorded in the booking transaction, exact error precedence, tenant isolation, virtual threads, ArchUnit layer rules, the 500-virtual-thread race test and 94.3 % line coverage, with a schema-valid manifest and ADRs for the main deviations (generator, Spring Security, Boot 4.2, JVM-first, H2). It is not yet complete against S3, S11, S13 and S14: OpenTelemetry is missing and untracked (F1), the full conformance profile is unevidenced (F2), the tracking files are stale (F3) and the manifest commands are not runnable as declared (F4). Close F1-F4 before claiming §9 / T7; F5-F11 can ship as small follow-ups; the hexagonal points (F12-F13) are advisory and worth a small refactor before the twins copy the pattern.
