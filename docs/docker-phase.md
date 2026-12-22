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
tmpfs, `mem_limit: 1g` with G1 since 2026-12-22 wave 3 (1280m with SerialGC earlier that day; see below), a bash `/readyz` healthcheck) and `compose.test.yaml` (test mode plus
`AFORO_TEST_BIND_ANY=true`, honoured only with test mode; the port stays published on 127.0.0.1).
Secrets: `python scripts/compose_secrets.py` (random, git-ignored, never printed). The suite runs on
the host with `AFORO_CONFORMANCE_TARGET=http://127.0.0.1:20182` and
`AFORO_CONFORMANCE_RECEIVER_URL=http://host.docker.internal:29101` (`make compose-test`); the API's
webhooks reach the host receiver, which covers the webhook-receiver part of D5.

- Stack with the `full` profile up and healthy in 48 s (`up -d --wait`, image already built).
- Full profile on a fresh database: **379/379** (acceptance 63, security 148, webhooks 6, race 5
  including the 300-client layer, contract 51, newman 106) in 541 s, the contract layer
  (Schemathesis) taking 460 s. Evidence: `evidence/2026-12-17/conformance-L01.json`.
- Memory, first run (`docker stats` every 10 s): API peak 767.6 MiB of its 768 MiB limit during the
  contract layer, PostgreSQL 121 MiB, Jaeger 86 MiB, system RAM peak 72.7 %.

### API memory limit (follow-up)

The JVM in the image takes `-XX:MaxRAMPercentage` of the container limit for the heap; the rest of
the process (metaspace, code cache, thread stacks, glibc malloc arenas, about 60 threads) is native
memory. Each option was measured with the full profile against compose (fresh database, `full`
profile, cgroup `memory.peak` and `memory.events` read from the API container afterwards):

| Limit | MaxRAMPercentage | Max heap | Result | API peak (`memory.peak`) | `memory.events` max / oom_kill |
|---|---|---|---|---|---|
| 768 MiB | 75 | 576 MiB | 379/379 | 767.6 MiB (`docker stats`) | not read |
| 768 MiB | 50 | 384 MiB | 379/379 in 504 s | 761 MiB (99 % of the limit) | 0 / 0 |
| **1 GiB** | **50** | **512 MiB** | **379/379 in 515 s** | **919 MiB (90 %)** | **0 / 0** |

Lowering the heap alone did not lower the peak: with a 384 MiB heap the process still reached
761 MiB, because native memory grew (in `/proc/1/smaps` the heap was fully resident and the rest
sat in 64 MiB-aligned anonymous regions, typical of glibc malloc arenas). The limit itself was
never hit (`memory.events` max 0), but a peak at 99 % leaves no room for a heavier load. Decision:
**`mem_limit: 1g` with `MaxRAMPercentage=50`** (Dockerfile and compose.yaml). The heap is the same
order as before, and the measured peak leaves about 105 MiB (10 %) free. Other figures for the
1 GiB run: PostgreSQL 124.5 MiB, Jaeger 71 MiB, system RAM peak 81.1 % (other repos' stacks were
running).

**`MALLOC_ARENA_MAX=2` (2026-12-21, not adopted).** Same protocol (full profile with Jaeger and
OTLP, fresh database, image `aforo-l01:docker-phase`, both runs back to back under the lock), plus
a latency probe after each run (`bench/k6-openapi.js`: 300 req/s on `GET /openapi.json` for 30 s,
twice, k6 on the compose network):

| Run | Result | Wall time (contract layer) | API `memory.peak` | API after run | k6 p50 / p95 / p99 (two runs) |
|---|---|---|---|---|---|
| default glibc arenas | 379/379 | 465 s (412.9 s) | **921 MiB** | 904 MiB | 1.10 / 1.64 / 1.94 ms; 1.10 / 1.63 / 1.88 ms |
| `MALLOC_ARENA_MAX=2` | 379/379 | 463 s (411.6 s) | **946 MiB** | 829 MiB | 1.13 / 1.65 / 1.96 ms; 1.11 / 1.61 / 1.89 ms |

`memory.events` max 0 and oom_kill 0 in both; k6 9,000 requests per run, 100 % 200, no drops.
Capping the arenas lowered the memory held after the run (-75 MiB) but not the peak, which is what
the limit has to cover, and throughput and latency did not change. The JVM in a 1 GiB container
picks SerialGC by ergonomics (below the server-class threshold), so the 512 MiB heap is fully
committed under load and native memory is about 400 MiB; the arenas are not the driver. Kept: the
1 GiB limit, no `MALLOC_ARENA_MAX` (ADR-0010). Baseline evidence:
`evidence/2026-12-21/conformance-L01-jvm-postgres.json` (and `-jvm-arena2-postgres.json`).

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
cache. Since 2026-12-21 (ADR-0010) the build also runs a training start that writes a JDK 25 AOT
cache (`app.aot`, 143 MiB) and the image starts with `-XX:AOTCache=app.aot -jar app.jar`: 774 MB,
build 48 s, ready in 7.5-8.3 s instead of 13.4-16.6 s, full suite 379/379 on PostgreSQL with a
`memory.peak` of 949 MiB (921 MiB before). The Trivy figures below the first list are for the
591 MB image; the AOT image was scanned on its own (next paragraph).

Trivy 0.77.0 (`aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36`):

- `image --severity HIGH,CRITICAL`, first build: **2 HIGH**, both CVE-2026-150246 in `login` and
  `passwd` 1:4.13+dfsg1-4ubuntu3.2 of the pinned Temurin base (fixed in 3.4; the base tag had no
  newer digest on Docker Hub). The Dockerfile now upgrades those two packages (E016). Rebuilt image:
  **0** High/Critical (Ubuntu 24.04 packages and the Java jars).
- AOT-cache image (2026-12-21, rebuilt from `2362f9e`, 774 MB, `image --scanners vuln`, Trivy
  container limited to 1 GiB, fresh vulnerability DB): **1 Critical with a fix, 0 High** (with or
  without a fix); 9 Medium with a fix, 43 Medium and 5 Low without. Ubuntu 24.04 packages: no
  High/Critical. The Critical is in the jars, not in the AOT cache: CVE-2026-118028 in
  `tomcat-embed-core` 11.0.27 (Tomcat `RewriteValve` rules do not stop processing; fixed in
  11.0.29; published 2026-11-19, after the wave 1 scan). The application configures no
  `RewriteValve`, so the flaw is not reachable here, but the version is still flagged. Wave 1
  (591 MB image): 0 Critical, 0 High.
- Fixed the same day (E025): Spring Boot 4.2.0 -> **4.2.1**, which manages Tomcat **11.0.30**
  (also Framework 7.1.1, Hibernate 7.4.18, Jackson 3.1.9), so no `tomcat.version` override is needed;
  no Gradle lockfile is used. AOT image rebuilt with `make image` (774 MB, `tomcat-embed-core-11.0.30`
  in `/app/lib`) and rescanned the same way: **0 Critical, 0 High** (with or without a fix);
  9 Medium with a fix, 43 Medium and 5 Low without, unchanged.
- Native image rebuilt on Boot 4.2.1 the same day (561 MB, 549 s, native-image peak RSS 8.72 GB,
  16.8 GB free before): Trivy **0 Critical, 5 High with a fix**, all Go stdlib 1.27.4
  CVEs (-97044/-97048/-97049/-97050/-97053, fixed in 1.27.5) in the Paketo `ca-certificates` helper
  binary of the pinned run image, the same family as wave 1 (6 High there). Nothing in our code or
  in the Ubuntu packages; it needs a Paketo builder released with Go 1.27.5 (proposal in STATE.md).
- Verification after the bump (under the lock): `make ci` green; full profile on PostgreSQL 18 against
  the rebuilt AOT image with Jaeger: **379/379** in 473 s (evidence
  `evidence/2026-12-21/conformance-L01-jvm-boot421-postgres.json`); native image on the same stack,
  fast profile: 273/273. API `memory.peak` in the full run **1020 MiB of the 1 GiB limit**
  (`memory.events` max 0, oom_kill 0; 896 MiB after the run), against 921-949 MiB in the three
  runs before the bump. ADR-0010 set 95 % as the point to revisit the limit; this run is above it.
- Limit revisited (2026-12-22, ADR-0010 amendment): two repeats at 1 GiB peaked at 1005 and 972 MiB;
  1.25 GiB with heap 50 % peaked at 1085 MiB (85 %, k6 p99 1.85-1.92 ms) and 1 GiB with heap 40 % at
  861 MiB (84 %, p99 1.93-1.98 ms), all 379/379 in 465-470 s. The API now runs with
  `mem_limit: 1280m`; the native override keeps 1 GiB.
- G1 (2026-12-22, ADR-0010 amendment 2): on the wave 3 image SerialGC peaked at 1170-1187 MiB of
  1.25 GiB; G1 peaked at 717 MiB at 1.25 GiB and 765 MiB (75 %) at 1 GiB, p99 1.89-1.95 ms, 379/379.
  The image now sets `-XX:+UseG1GC` and compose.yaml is back to `mem_limit: 1g`.

### Wave 3 sweep (2026-12-22, ADR-0011)

Every finding with a fix fixed; counts before -> after (Trivy 0.77.0, all severities):
- Gradle dependencies, prod and dev (193 coordinates): 0 -> 0.
- `trivy fs` on tracked files: 1 Low misconfig (DS-0026, no HEALTHCHECK) -> 0.
- JVM image: 9 Medium with a fix -> 0 (rebuilt Temurin digest + `apt-get upgrade`); 43 Medium and
  5 Low without a fix remain, listed by ID in docs/security-notes.md. 0 Critical, 0 High.
- Native image: 5 High + 1 Medium with a fix -> 0 (Paketo builder 0.0.246, run image 0.0.179, runtime
  CA helper disabled; the pin bump alone kept the Go 1.27.4 helper); 25 Medium without a fix remain.
  Native image 551 MB; full profile on PostgreSQL 18 with Jaeger 379/379 in 470 s, peak 443 MiB.
- Paketo JVM comparison image (not shipped): 5 High fixed by the same CA-helper setting; 1 High +
  1 Medium remain in the `jvm-vendors` helper (x/net 0.63.0, no Paketo release with 0.64.0 yet).
- JVM image with the fixes: 379/379 (runs in the table of ADR-0010 amendment 2), 790 MB.
- `fs` on the repository (vuln, secret, misconfig; `.aforo-spec`, `reports`, `build`, `.gradle`,
  `deploy/secrets` skipped): **0** High/Critical. Trivy found no Gradle lockfile, so dependencies
  are covered by the image scan of the jars, not by `fs`.

### Paketo (Cloud Native Buildpacks)

`./gradlew bootBuildImage` -> `aforo-l01:paketo`. Builder and run image pinned by digest in
`build.gradle.kts`: `paketobuildpacks/builder-noble-java-tiny:0.0.243@sha256:e07895a51330c2d2d7da9f9926c6e3b5aeca1b751af711cc4c2a43660f2da041`
and `paketobuildpacks/ubuntu-noble-run-tiny:0.0.177@sha256:fecac62195ef25b09fc71e6b98d45e7ab958f816cc3be55fcc9057711ac14b54`
(vendor images of the Paketo project, not Docker official images). BellSoft Liberica JRE 25.0.5.

- Build 2 min 11 s (cold builder pull included). Image **794 MB** (`docker image inspect`), against
  591 MB for the Dockerfile image.
- Startup (`docker run -m 1g`, production mode with H2, wall time to the first 200 on `/readyz`,
  3 runs): 16.8 s, 17.0 s, 17.1 s; Spring reports `Started` in 13.8-14.1 s. RSS after start
  339-353 MiB. The laptop was shared with other stacks, so absolute times are high.
- Trivy image (HIGH/CRITICAL): Ubuntu packages 0, application jars 0, **8 HIGH in the buildpacks'
  Go helper binaries** (`bellsoft-liberica/helper`: golang.org/x/net v0.63.0, CVE-2026-97044 and
  -97047, fixed in 0.64.0; `ca-certificates/helper`: Go stdlib 1.27.4, CVE-2026-97044/-97047/-97048/
  -97049/-97050/-97053, fixed in 1.27.5). They are not in our code and cannot be patched here.
  Proposal: bump the builder pin when Paketo releases helpers built with Go 1.27.5 and x/net 0.64.0,
  and rescan; until then the Dockerfile image (0 High/Critical) is the one to use. Wave 3 (ADR-0011):
  builder 0.0.246 / run image 0.0.179 with the CA helper disabled; the `jvm-vendors` x/net finding
  (1 High, 1 Medium) is still open upstream.

### GraalVM native image

`./gradlew bootBuildImage -Paforo.native=true` applies `org.graalvm.buildtools.native` 1.1.21 (only
with that property) and builds `aforo-l01:native` with the same pinned builder (`BP_NATIVE_IMAGE`,
BellSoft Liberica NIK; native-image heap `-J-Xmx10g`).

Fixes on the way (4 rounds):
- E017: Spring AOT sources broke `-Werror`; the flag now applies to our sources only.
- E018: native-image ran out of heap at `-J-Xmx6g` after 18 min 36 s; `-J-Xmx10g` works.
- E020: the binary failed at startup (`aforo/problems.yaml` not found): `NativeHints` registers the
  contract resources and the Flyway migrations.
- E021: responses were written as `{}`: the API serializes records with Jackson from `byte[]`
  handlers, so AOT could not infer them; `NativeHints` registers binding hints for every record
  under `dev.aforo` (scanned at AOT time). Unit test `NativeHintsTest`.

Final build: 5 min 41 s (native-image peak RSS 9.25 GB, CPU load 10.85). Executable 252.5 MB;
OCI image **554 MB** (`docker image inspect`).

| Image | Size | Ready on `/readyz` (3 runs) | Spring `Started` | Memory after start |
|---|---|---|---|---|
| Dockerfile (Temurin JRE), JarLauncher | 591 MB | 14.8 / 13.4 / 14.7 s; 16.6 / 15.0 / 14.9 s (2026-12-21) | 11.9-14.5 s | 360-407 MiB |
| Dockerfile with JDK AOT cache (ADR-0010, current) | 774 MB | 8.3 / 7.5 / 7.8 s (2026-12-21) | 6.0-6.3 s | 309-319 MiB |
| Paketo JVM (Liberica JRE) | 794 MB | 16.8 / 17.0 / 17.1 s | 13.8-14.1 s | 339-353 MiB |
| Paketo native | 554 MB | 1.35 / 1.37 / 1.39 s | 0.60-0.66 s | 117-118 MiB |

(`docker run -m 1g`, production mode with H2, wall time from `docker run` to the first 200; the
laptop was shared with other stacks. The Paketo rows are from 2026-12-17; on 2026-12-21, in the same
session as the Dockerfile row, the native image measured 2.12 / 1.35 / 1.33 s, Spring `Started`
0.67-1.08 s, 111-119 MiB.)

- Conformance against the native container in test mode (H2 in memory, fast profile, under the
  lock): **273/273** (acceptance 63, security 148, webhooks 6, race 5, contract 51) in 58 s; container
  memory 292 MiB at the end.
- Full profile against the native image on PostgreSQL 18 (2026-12-21, `make compose-native-test`
  with the `full` profile and `AFORO_OTLP_ENDPOINT=http://jaeger:4318`, fresh database, under the
  lock): **379/379** (acceptance 63, security 148, webhooks 6, race 5 including the 300-client
  layer, contract 51, newman 106) in 472 s, the contract layer taking 418 s. Evidence:
  `evidence/2026-12-21/conformance-L01-native-postgres.json`. API cgroup `memory.peak` **517 MiB**
  (1 GiB limit; `memory.events` max 0, oom_kill 0), 146 MiB after the run; PostgreSQL 130 MiB,
  Jaeger 71 MiB. Jaeger held traces of `http post/get/delete/patch` and
  `task webhookDispatcher.poll` spans for service `aforo-l01` (200 traces queried).
  Flyway logs `Unable to scan location: /db/migration/postgresql (unsupported protocol: resource)`
  at start in the native image, but applies V1-V5 (readyz reports schema 5); noise, not changed.
- Smoke in production mode: register 201 (token pair complete), login 200, create and read an
  organization 201/200, no token 401, invalid body 422, no exception in the log.
- Trivy image (HIGH/CRITICAL): Ubuntu 0, Java 0, **6 HIGH** in the `ca-certificates` buildpack
  helper (Go stdlib 1.27.4, same CVEs as in the Paketo JVM image); same proposal.
- OTLP (2026-12-21, E022, ADR-0009): span export used to be switched by system properties in `main`,
  but Boot's exporter beans sit behind conditions that a native image evaluates at AOT time;
  `processAot` registered no exporter, so the native image could never export spans.
  `OtlpSpanExport` now registers the exporter always and reads `OTEL_EXPORTER_OTLP_ENDPOINT` at
  start. Native image on the compose stack (`compose.native.yaml`, PostgreSQL 18, profile `full`):
  Jaeger lists service `aforo-l01` with `http get /readyz`, `http get /openapi.json` and
  `task webhookDispatcher.poll` spans. Metric export stays JVM-only. The Paketo image does not set
  `SERVER_ADDRESS`, so `compose.native.yaml` does (E023).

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

- D7 GHCR publishing needs a `write:packages` token: Miguel's.

## D7: devcontainer (built 2026-12-21)

Built and started with the devcontainer CLI 0.93.0 (`npx @devcontainers/cli build|up
--workspace-folder .`, Docker Desktop, image build lock held):

| Round | Python feature | Build | `up` (post-create) | Image | Result |
|---|---|---|---|---|---|
| 1 | `version: 3.13` | 294 s (CPython 3.13.5 compiled from source) | failed in 1 s | 3.80 GB | `git config`: "not in a git directory" (E024) |
| 2 | `version: os-provided` | 127 s | 160 s | 3.45 GB | post-create done |

- E024: the workspace is a bind mount owned by another uid, so git refuses the repository
  (`safe.directory`); the post-create now adds `${containerWorkspaceFolder}` to `safe.directory`
  before setting the hooks path. Codespaces clones inside the container and is not affected.
- The base image already ships Python 3.13.5; `os-provided` adds `venv` and pipx from the
  distribution instead of compiling the same version (build 294 s -> 127 s, image -0.35 GB).
- `runArgs: --memory=4g` (laptop memory rule); `.devcontainer/devcontainer-lock.json` pins the
  feature versions by digest (node 1.7.1, python 1.8.2).
- Checked inside: OpenJDK 25.0.5, Python 3.13.5 with `venv`, uv 0.14.0, Node 22.24.0, npm 10.9.9,
  GNU Make 4.4.1, git 2.56.1, `core.hooksPath=.githooks`, user `vscode`, memory limit 4 GiB;
  `./gradlew test --tests AforoApplicationTest --tests 'dev.aforo.infrastructure.config.*'`
  BUILD SUCCESSFUL in 2 min 20 s (cold Gradle cache in the container).
- Not run inside: `make spec` / conformance (needs the r1-aforo-spec checkout next to the repo).

## Teardown

`docker compose --profile full down -v`; images `aforo-l01:docker-phase`, `aforo-l01:paketo`,
`aforo-l01:native`, the Paketo builder and run images and the devcontainer base image removed; the
`pack-cache-*` volumes of both buildpack builds and `aforo-l01-trivy-cache` removed;
`docker builder prune -f`. Disk checked with `df -h /c` and the size of `docker_data.vhdx` before
every build (C: never below 60 GB free in the follow-ups).

## Incident: disk full (E015)

At 13:34 drive C: reached 0 bytes free while six agents built images without pruning; the Docker
engine DB was corrupted and Miguel approved wiping all Docker data. Rule since then: `df -h /c` before
every build, pull or heavy test; at least 20 GB free or do not start; prune own images and build cache
after each step; remove built images at teardown.
