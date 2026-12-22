# Journal

## 2026-11-20
- Session S001 started 23:00 (-05:00) on the R1 line after r1-aforo-spec v1.0.0. Created
  `Trysac/l01-ref-api-spring-boot` (private until §9, 11 topics). Toolchain without Docker:
  local JDK 25, cached Gradle 9.7.1, Spring Boot 4.2.0; spec pinned to v1.0.0 in `.aforo-spec/`.
- Part A (foundation, auth, orgs, members, venues, events) committed: 78 tests, 16/54 Hurl files green, the rest wait for part B. No Spring Security: three servlet filters give the contract precedence (405, 413, 401, 429). Filed 11 spec issues on r1-aforo-spec (Trysac/r1-aforo-spec#1..#11).
- Part B done: every conformance layer green (fast, 246/246), 105 own tests, 94.2 % line coverage, 500-thread race exact. First green `make ci` 1.6 min (351 tests). Filed spec issues #12-#18.
- Reviews (code 4 major, security 1 major, architecture 4 major, no blockers) resolved in one batch; full suite 344/344 again; released v1.0.0. Session S001 closed (130 min, estimated USD 54.84 API-equivalent by difference of ccusage readings).

## 2026-11-21 (session S002, contract 1.1.0)
- Brought L01 to r1-aforo-spec 1.1.0 on `feat/spec-1.1`. New tests failed first (7 red), then
  passed: iCal in UTC with no `TZID` (#15); a second revoke answers `204` with one audit entry,
  and another owner's token is `404` (#16); delivery wire times on the business clock with a
  real-clock `due_at` for scheduling (#17, migration V4); a replay keeps the recorded
  `Content-Language` and `Accept-Language` is ranked by `q` (#18, ADR-0007 note). #7 (no-op
  `PATCH` of events, venues and members) was already compliant and is now pinned.
- Spec pin moved to `v1.1.0` (`.aforo-spec/` fetched and checked out, `make spec`), contract
  copies resynced. The suite reports `specVersion` from the seed (`1.0.0`) even on tag v1.1.0.
- Full profile 350/350 (acceptance 59, security 135, webhooks 6, race 5, contract 47, newman 98).

## 2026-11-21 (session S003, contract 2.0.0)
- Brought L01 to r1-aforo-spec 2.0.0 on `feat/spec-2.0` (issue #3). `addMember` is now a
  uniform invitation: `202` with an `Invitation` for any email, no lookup of the account, the
  pending invitation returned on a repeat; new owner listing and revoke, the invitee's listing
  and acceptance, table `invitations` (migration V5) and the `invite` limit (20 per 600 s,
  each limiter window keeps its own length). Calendar tokens: any owner revokes any token of
  the organization again (2.0.0 erratum to #16).
- 14 new or changed tests failed first, then passed. The first `make ci` failed Hurl `172`:
  the acceptance's `membership.create` audit needs the user id as `resourceId`. Fixed; `make
  ci` green (147 own tests, 94.4 % lines, fast suite 273/273).
- Full profile 379/379 on 993dac7 (acceptance 63, security 148, webhooks 6, race 5, contract
  51, newman 106); `SEC-ENUM-01` passes. Released v1.1.0.

## 2026-12-16 (session closure, C7)
- Closure pass on a fresh clone of `main` (b3c23e3). `make ci` green: 420 tests, JaCoCo gate, fast conformance 273/273, gitleaks clean.
- First two `make ci` runs failed in the Hurl layer (`La sintaxis del comando no es correcta`): the 65 absolute file paths in a long checkout path exceed the `cmd.exe` 8191-character limit of `hurl.cmd`. Environment issue, not a code defect; third run used `hurl.exe` directly and passed. Documented in README "How to verify".
- osv-scanner (Gradle graph) flagged `bcprov-jdk18on` 1.82 (5 advisories). Bumped to 1.85; `make ci` re-run green. gitleaks clean over the full history; semgrep: 2 accepted dev-tool findings, see docs/security-notes.md.
- `portfolio.yaml` fixed to pass the hub validator (mesh objects, evidence kinds, outcome length, evidence entries). STATE.md corrected: the repo is public (0 commits with the UTP address).

## 2026-12-17 — Docker phase, paused (laptop incident)
- D1 done in the working tree: Testcontainers PostgreSQL 18.7 (pinned digest, no Ryuk, shutdown hook).
  `PostgresLockingTest` (tag `docker`) 2/2; whole suite with `AFORO_TEST_DB=postgres` 150/150 (first
  run 148/150: two tests compared the raw audit patch text, which PostgreSQL `jsonb` re-formats; the
  tests now compare parsed JSON). `AFORO_TEST_BIND_ANY` added with a unit test.
- In-container Gradle download timed out (10 s wrapper timeout): the Dockerfile now takes the host jar.
- 13:34: drive C: reached 100 % (0 bytes free; Gradle failed with "insufficient disk space") and
  Docker Desktop stopped ("unable to start"); the image build was cut (E015). Cause: C: full while six
  parallel agents built images without pruning; the Docker engine DB was corrupted and Miguel approved
  wiping all Docker data. Resumed with 63 GB free under the disk rule: `df -h /c` before every build,
  pull or heavy test, at least 20 GB free or do not start, prune own images and build cache after each
  step, remove built images at teardown. Lesson: clean as you go; disk is a shared resource like RAM.
- D1 pushed before any new build (push finished work before each build).

## 2026-12-17 (continued) — Docker phase results
- D1 pushed in df376b6 (make ci green, 421 tests).
- D3: image 591 MB; Trivy image found 2 HIGH (CVE-2026-150246, login/passwd in the pinned Temurin
  base, no newer digest) -> Dockerfile upgrades those two packages, rescan 0 (E016). Trivy fs 0.
- D4: ZAP API scan on the production-like stack, authenticated: 0 High, 0 Medium, 1 Low (CORP header).
- D2/D5/D6: full conformance against compose on PostgreSQL 18: 379/379 in 541 s, Jaeger receiving
  OTLP traces, at most 19 backends waiting on row locks. The API peaked at 767.6 of 768 MiB during
  the contract layer without an OOM kill: the limit has no headroom (proposal in docs).
- The conformance lock was held by other repos for about 70 minutes; ZAP ran in the meantime.
- Paketo and the native image not run: C: fell to 19 GB free (below the 20 GB rule) and Docker's
  data disk does not shrink without compaction; no new builder images pulled.

## 2026-12-17 (evening) — Docker phase follow-ups
- Docker's data disk was deleted again at 16:55 (not sparse: 62 GB on disk for 6 GB of data);
  images pulled again by digest. df and the vhdx size checked before each build.
- API memory: 768 MiB/75 % peaked at 767.6 MiB; 768 MiB/50 % still 761 MiB (native memory grew);
  chosen 1 GiB/50 %: 379/379, memory.peak 919 MiB, no OOM. Details in docs/docker-phase.md.
- Paketo image 794 MB, ready in ~17 s; Trivy 8 HIGH only in buildpack Go helpers (E019 on the
  way: Trivy DB mirror stalled, ghcr.io used).
- Native: E017 (-Werror on AOT sources), E018 (native-image OOM at 6 GB, OK at 10 GB), E020
  (resources missing at start) in progress.
- Devcontainer written, not built (base image checked).
- Native finished: E020 (resources) and E021 (record reflection, `{}` responses) fixed with
  NativeHints; native image 554 MB, ready in ~1.4 s, 118 MiB after start, fast conformance 273/273.
  Every image, builder image and pack/trivy cache volume of this repo removed afterwards.

## 2026-12-21 — wave 2 (backlog item 8), unclean reboot
- Started the item-8 follow-ups (MALLOC_ARENA_MAX, native image full conformance on PostgreSQL and
  OTLP, devcontainer build, Dockerfile startup timing). About 10 minutes in, at ~16:46, the laptop
  rebooted uncleanly while `./gradlew processAot -Paforo.native=true` ran (no image build, no
  container of this repo running, nothing committed yet). After the restart: working tree clean,
  no lock left, no container of this repo; resumed from the same step.
- Native OTLP: `processAot` showed no OTLP span exporter bean (Boot's conditions are frozen at AOT
  time). ADR-0009: `OtlpSpanExport` always registers the exporter and reads the endpoint at start
  (E022). The Paketo image does not set `SERVER_ADDRESS` (E023, `compose.native.yaml`).
- Native image on PostgreSQL 18, full profile: 379/379 in 472 s, peak 517 MiB, Jaeger traces.
- `MALLOC_ARENA_MAX=2`: 379/379, peak 946 MiB vs 921 MiB baseline, same latency; not adopted.
- JDK 25 AOT cache in the Dockerfile image (ADR-0010): ready 7.5-8.3 s vs 13.4-16.6 s, 379/379,
  peak 949 MiB, k6 p99 1.63-1.67 ms vs 1.88-1.94 ms; image 774 MB. Adopted.
- Devcontainer built with the devcontainer CLI: first `up` failed on git `safe.directory` (E024);
  python feature `os-provided` (build 294 s -> 127 s). Tools and unit tests checked inside.
- README no longer says the Docker phase, OCI and native images are pending.
- Lock waits: the conformance lock was held by other repos for long stretches (one holder ~67 min).
- Trivy on the AOT-cache image rebuilt from 2362f9e (Trivy limited to 1 GiB): 1 Critical with a fix
  (CVE-2026-118028, tomcat-embed-core 11.0.27 -> 11.0.29, RewriteValve, not configured here), 0 High,
  Ubuntu packages clean. Recorded as E025 with a bump proposal; not fixed in this wave.
- E025 fixed: Spring Boot 4.2.1 manages Tomcat 11.0.30, so Boot was bumped instead of overriding
  `tomcat.version`. AOT image rebuilt with `make image` and rescanned: 0 Critical, 0 High.
- E026: `make image` failed on Windows (make runs simple recipe lines without a shell, cmd.exe cannot
  start `./gradlew`); `GRADLE := sh ./gradlew ...` works on both.
- After the bump: make ci green, full suite 379/379 on PostgreSQL (473 s), native fast 273/273.
  JVM API memory.peak 1020 MiB of 1 GiB (no limit event), above the ADR-0010 95 % mark: left open.
- Native image rebuilt (8.72 GB peak RSS): Trivy 0 Critical, 5 High in the Paketo Go helper.

## 2026-12-22 — API memory limit (wave 2 close)
- Two repeats of the full suite at 1 GiB on the Boot 4.2.1 image: peak 1005 and 972 MiB (98 %, 95 %).
- 1.25 GiB / heap 50 %: peak 1085 MiB (85 %), p99 1.85-1.92 ms; 1 GiB / heap 40 %: 861 MiB (84 %),
  p99 1.93-1.98 ms. Chose 1.25 GiB (ADR-0010 amendment); all four runs 379/379.
- The conformance lock was held by l04 for about 30 minutes for a make ci + push before this run.

## 2026-12-22 — wave 3: every vulnerability fixed (decisions delegated by Miguel)
- Sweep before: Gradle deps 0 (193 coordinates, prod+dev); trivy fs 1 Low misconfig (DS-0026);
  JVM image 9 Medium with a fix + 43 Medium/5 Low without; native 5 High + 1 Medium with a fix + 25
  Medium without.
- Fixes (ADR-0011): Temurin rebuilt digest + apt-get upgrade (E027); Paketo builder 0.0.246 / run
  0.0.179 and no runtime CA helper (E028, the bump alone did not remove the Go stdlib Highs);
  Dockerfile HEALTHCHECK (E029). After: 0 Critical, 0 High, 0 with a fix everywhere; residue listed
  by ID in docs/security-notes.md.
- C: dropped to 20-22 GB; image builds waited for the 25 GB gate; Trivy moved to the shared cache.

## 2026-12-22 · first `make ci` on Linux

- Clean clone of 8caab4b on Ubuntu 24.04 (WSL2). `make spec` failed without a sibling `../r1-aforo-spec`; it now falls back to GitHub, as the other implementations do.
- `make ci` failed with `PermissionError: gradlew` (mode 100644); `gradlew` and `.githooks/pre-push` are now 100755. Green afterwards: 425 tests, 0 failed.
