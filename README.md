# Aforo API · Java / Spring Boot

[Español](README.es.md) · [Contract (r1-aforo-spec 2.0.0)](https://github.com/Trysac/r1-aforo-spec) ·
[Decisions](docs/adr/) · [Development report](docs/development-report.md)

> **The contract is not public yet.** It lives with its conformance suite in `r1-aforo-spec`, a private
> repository for now: links to it return 404, and the commands that download it (`make setup`, the conformance
> profiles) only work for its owner. The results below come from local runs, with their evidence in this repository.

The **pilot implementation** of Aforo, a capacity-booking API (talks, workshops, rooms,
classes) that ten R1 implementations build from one contract. Java 25, Spring Boot 4.2,
virtual threads, JPA/Hibernate 7, Flyway, PostgreSQL 18 (H2 in PostgreSQL mode for
local-lite). It never sells more seats than exist: the booking decision runs under a
pessimistic lock on the event row.

## Scoreboard result

<!-- metrics:start -->
| Check (Aforo conformance suite 2.0.0, local-lite, `evidence/2026-11-21/`) | Result |
|---|---|
| Hurl acceptance | 63/63 files, 1,622 assertions |
| Race (300 clients, 50 seats, waitlist) | exact: 50 confirmed, 25 waitlisted, 225 `event-full` |
| Schemathesis (500 examples per operation) | 0 failures |
| Security layer (roles, tenants, JWT forgeries, rate limits, CSV, test mode, email enumeration) | 148/148 |
| Webhooks · Newman | 6/6 · 106/106 |
| Own tests · line coverage | 147 tests · 94.4 % (JaCoCo, gate 85 %) |
| In-repo race (500 virtual threads) | exact 50 / 25 / 425 |
| Docker phase (`docs/docker-phase.md`) | full suite 379/379 on PostgreSQL 18 (JVM and native images) · ZAP 0 High, 0 Medium |
<!-- metrics:end -->

## Start in 3 commands

```bash
make setup     # Gradle deps, pinned spec checkout (.aforo-spec at v2.0.0), pre-push hook
make run       # API in test mode on 127.0.0.1:20180 (fixed clock, seeded H2)
make e2e       # the full Aforo conformance suite against a fresh jar
```

Requirements: JDK 25 (`JAVA_HOME`), `uv` and Node 22+ for the conformance suite. No Docker
needed for local-lite.

Tests: `make test` (unit, slice and architecture tests with coverage); full local gate: `make ci`.

## Architecture

```mermaid
flowchart TB
  f[web filters: correlation, routing 404/405/413, auth 401/429] --> c[web controllers]
  c --> uc[application use cases + TenantAccess]
  uc --> d[domain rules: RN-01..RN-14]
  uc --> p[ports: repositories, clock, crypto, schema, rate limits, outbox]
  i[infrastructure: JPA, Flyway, Nimbus JWT, argon2id, JDBC idempotency] --> p
  uc -->|SELECT ... FOR UPDATE| db[(PostgreSQL 18 / H2)]
  w[WebhookDispatcher @Scheduled, SKIP LOCKED] --> db
  w -->|HMAC Aforo-Signature| r[receivers]
```

Layers are enforced by ArchUnit: the domain depends only on the JDK, `web` never touches JPA.

## Concurrency strategy

**Pessimistic row lock** ([ADR-0001](docs/adr/0001-pessimistic-row-lock.md)). Book, cancel,
check-in, publish, cancel-event and capacity changes lock the event row first
(`SELECT … FOR UPDATE`), recompute the counters, decide and write; FIFO promotion of the
waitlist runs in the same transaction. Idempotency keys are claimed in their own committed
transaction and the `201` is recorded with the booking
([ADR-0006](docs/adr/0006-idempotency-and-outbox.md)). Webhooks go through a transactional
outbox, so no remote call happens while the lock is held.

## Decisions

[`docs/adr/`](docs/adr/): pessimistic lock (0001), hand-written controllers validated against
the contract (0002), JVM first and native later (0003), versions and local-lite (0004),
servlet filters instead of Spring Security for the contract's error precedence (0005),
idempotency and outbox (0006), own problem writer and derived counters (0007), operations
hardening (0008), OTLP span export decided at run time (0009), JDK AOT cache in the JVM image
(0010).

## Ports

| Port (127.0.0.1) | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
| 20190 | webhook receiver used by the in-repo tests |

## How it was built

Built by AI agents (Claude Code) under a written protocol: one orchestrator plus bounded
writer and reviewer agents. As the R1 pilot it filed 18 spec issues on `r1-aforo-spec`
(#1–#18). Cost, time and every error are in [`devlog/`](devlog/) and the
[development report](docs/development-report.md).

## Limitations

- Local-lite runs on H2; PostgreSQL 18 behavior (`SKIP LOCKED`, partial unique index, `jsonb`)
  is verified in the Docker phase ([`odd/tasks/docker-phase.md`](odd/tasks/docker-phase.md)).
- Images (Dockerfile on Temurin JRE, Paketo JVM, GraalVM native) are built locally, not published
  (GHCR needs a token). The native image exports traces but not OTLP metrics (ADR-0009).
- One hot event serializes its bookings by design.

## Work with me

Need someone to read and assess an enterprise Java codebase (transactions, locking, N+1)?
See the portfolio hub for contact details.

License: [MIT](LICENSE).

## How to verify

Prerequisites: JDK 25, Python 3.12, uv, Node 24 and `make` (on Windows, Git Bash).

```bash
make setup   # toolchain check and dependencies
make spec    # clone r1-aforo-spec at the pinned tag into .aforo-spec and install its tools
make ci      # build, tests, JaCoCo gate, fast conformance profile, secret scan
```

Expected: `make ci` ends with `conclusion: success`; the fast conformance profile reports 273 passed, 0 failed. Windows note: the Hurl layer passes about 65 file paths to `hurl`; if `.aforo-spec` sits in a very long path, `hurl.cmd` hits the 8191-character `cmd.exe` limit. Clone to a short path or put `hurl.exe` (from `.aforo-spec/node_modules/@orangeopensource/hurl/dist`) on `PATH` and remove the `.cmd` shims.
