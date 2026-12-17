# Docker phase

Run on 2026-12-17 on the development laptop (Windows 11, Docker Desktop 29.10.2, WSL capped at 24 GB,
other repos' stacks running in parallel). Tasks and status: `odd/tasks/docker-phase.md`.

## Pinned images (official, tag@digest)

| Use | Image |
|---|---|
| Database (Testcontainers and compose) | `postgres:18.7-trixie@sha256:768da55bc59463b98ff61568830df30af8bd092a37cd58b96de65ce3ceb8b2a1` |
| Runtime base of the API image | `eclipse-temurin:25.0.5.1_2-jre-noble@sha256:4d4dcd22a86e89648ddee73ca484ae307df38d26c33a7475fe0b0458d2da2c0e` |
| Traces (compose profile `full`) | `jaegertracing/jaeger:2.11.0@sha256:b585df1b6299bbbd16bf7c679da30389349736e4b6bc8f4f500142a75bf26ca8` |

Testcontainers' Ryuk is disabled (its image is not an official one); `PostgresContainer` stops the
container with a JVM shutdown hook.

## D1: tests on PostgreSQL 18

```bash
AFORO_WITH_DOCKER=true TESTCONTAINERS_RYUK_DISABLED=true make test-postgres
```

`PostgresLockingTest` (tag `docker`, 2/2) checks the server version, `lock_timeout` 5 s, Flyway at V5,
that two transactions using `FOR UPDATE SKIP LOCKED` take disjoint rows, and that `FOR UPDATE NOWAIT`
on a locked row fails with SQLSTATE 55P03. With `AFORO_TEST_DB=postgres` the whole suite ran against
PostgreSQL 18.7: 150/150 in 3 min 20 s (first run 148/150, E014: two tests compared `jsonb` text).

## D2: compose stack and the full conformance suite

`compose.yaml` (PostgreSQL 18.7 with `mem_limit: 512m` and `pg_isready`; API read-only with `/tmp`
tmpfs, `mem_limit: 768m`, a bash `/readyz` healthcheck) and `compose.test.yaml` (test mode plus
`AFORO_TEST_BIND_ANY=true`, honoured only with test mode; the port stays published on 127.0.0.1).
Secrets: `python scripts/compose_secrets.py` (random, git-ignored, never printed). The suite runs on
the host with `AFORO_CONFORMANCE_TARGET=http://127.0.0.1:20182` and
`AFORO_CONFORMANCE_RECEIVER_URL=http://host.docker.internal:29101` (`make compose-test`); the API's
webhooks reach the host receiver, which covers the webhook-receiver part of D5.

- Stack with the `full` profile up and healthy in 48 s (`up -d --wait`, image already built).
- Full profile on a fresh database: **379/379** (acceptance 63, security 148, webhooks 6, race 5
  including the 300-client layer, contract 51, newman 106) in 541 s, the contract layer
  (Schemathesis) taking 460 s. Evidence: `evidence/2026-12-17/conformance-L01.json`.
- Memory (`docker stats` every 10 s): API peak 767.6 MiB of its 768 MiB limit during the contract
  layer, not OOM-killed (`OOMKilled=false`, 0 restarts); PostgreSQL 121 MiB; Jaeger 86 MiB. System
  RAM peak 72.7 %. The API limit has no headroom: raise it to 1 GB or lower `MaxRAMPercentage`
  before using this stack for load (not changed in this run, not measured).

## D6: lock contention on PostgreSQL

`scripts/pg_lock_sample.py` sampled `pg_stat_activity` every 0.25 s through `docker exec psql` for
the whole full-profile run (1,246 samples over 541.6 s): lock waits appeared in 7 samples, at most
**19 backends waiting** on a lock at once, with `transactionid` and `tuple` wait events (row locks
behind `FOR UPDATE` on the same event in the race layer); at most 20 active and 21 total backends
(Hikari pool of 20). No `lock_timeout` error surfaced in the suite (race 5/5).

## D3: image and Trivy

`make image` builds the boot jar on the host and packages it (layers unpacked, Temurin 25 JRE,
user 10001, read-only root filesystem in compose). Building inside the container was dropped
(E013). Measured: `aforo-l01:docker-phase` 591 MB (`docker image inspect`); rebuild 26 s with a warm
cache.

Trivy 0.77.0 (`aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36`):

- `image --severity HIGH,CRITICAL`, first build: **2 HIGH**, both CVE-2026-150246 in `login` and
  `passwd` 1:4.13+dfsg1-4ubuntu3.2 of the pinned Temurin base (fixed in 3.4; the base tag had no
  newer digest on Docker Hub). The Dockerfile now upgrades those two packages (E016). Rebuilt image:
  **0** High/Critical (Ubuntu 24.04 packages and the Java jars).
- `fs` on the repository (vuln, secret, misconfig; `.aforo-spec`, `reports`, `build`, `.gradle`,
  `deploy/secrets` skipped): **0** High/Critical. Trivy found no Gradle lockfile, so dependencies
  are covered by the image scan of the jars, not by `fs`.

Paketo (`bootBuildImage`) and the GraalVM native image were not run: see the task table.

## D4: OWASP ZAP API scan

`zap-api-scan.py` (`zaproxy/zap-stable:2.17.1@sha256:d0fa70b1d435b883ed66ab97f8b50a5406dc75e9fbaeef80a8884293c8f9437c`)
on the production-like stack (`docker compose --profile full up -d --wait`, no test mode) from the
compose network, OpenAPI from `http://api:8080/openapi.json`, authenticated as a user registered
through the API that owns one organization (Bearer header through the replacer `-z` config; the
token is never printed). 61 imported URLs, 161 URLs in total, 51 s.

- **0 High, 0 Medium.** FAIL 0, WARN 1, PASS 119.
- Low: `Cross-Origin-Resource-Policy Header Missing or Invalid` (90004) on 5 responses (reported,
  not changed; same finding as the sibling implementations).
- Informational: client-error responses (expected 4xx, 168), one authentication request, one
  session-management response, a token-like value in a URL (the calendar feed token, by contract
  design), non-storable content.
- Limit: the access token is short-lived; requests after its expiry ran unauthenticated.

## D5: Jaeger

`docker compose --profile full` adds Jaeger 2.11.0 (UI on 127.0.0.1:20186); with
`AFORO_OTLP_ENDPOINT=http://jaeger:4318` the API exports spans over OTLP/HTTP. Checked through the
Jaeger query API during the conformance run: service `aforo-l01` listed, traces with HTTP server
spans (`http get /readyz`) and scheduled-task spans (`task webhookDispatcher.poll`).

## Not run

- `bootBuildImage` (Paketo) and the GraalVM 25 native image (D3): at the end of the run drive C: had
  19 GB free, below the 20 GB rule, and Docker's data disk is not sparse, so no new builder images
  were pulled. Proposal for Miguel: compact Docker's disk, then run both with their builder images
  pinned by digest and remove them afterwards.
- D7 (GHCR, devcontainer) needs a `write:packages` token: Miguel's.

## Teardown

`docker compose --profile full down -v`, `docker rmi aforo-l01:docker-phase`, the
`aforo-l01-trivy-cache` volume removed, `docker builder prune -f`.

## Incident: disk full (E015)

At 13:34 drive C: reached 0 bytes free while six agents built images without pruning; the Docker
engine DB was corrupted and Miguel approved wiping all Docker data. Rule since then: `df -h /c` before
every build, pull or heavy test; at least 20 GB free or do not start; prune own images and build cache
after each step; remove built images at teardown.
