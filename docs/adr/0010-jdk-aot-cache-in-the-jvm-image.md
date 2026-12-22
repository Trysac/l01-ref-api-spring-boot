# ADR-0010: JDK 25 AOT cache in the JVM image; no malloc arena cap

- Status: accepted, amended 2026-12-22 (API memory limit 1.25 GiB)
- Date: 2026-12-21
- Amends: ADR-0003 (JVM start-up profile)

## Context and problem statement
The Dockerfile image (Temurin 25 JRE, 1 GiB limit, `MaxRAMPercentage=50`) took 13.4-16.6 s from
`docker run` to the first 200 on `/readyz` (Spring `Started` 11.9-14.5 s) on the shared laptop, and
its API peaked at 921 MiB of the 1 GiB limit in the full conformance run. Two cheap levers were
measured: capping glibc malloc arenas (`MALLOC_ARENA_MAX=2`) for memory, and a JDK 25 AOT cache
(JEP 483/514/515: classes loaded and linked ahead of time, method profiles) for start-up.

## Decision drivers
- Lower peak memory or start-up without losing throughput or latency.
- Keep the image official-base, non-root and reproducible from `make image`.

## Considered options
1. `MALLOC_ARENA_MAX=2` in the container environment.
2. AOT cache: a training start during `docker build` (`-XX:AOTCacheOutput`, in-memory H2,
   `spring.context.exit=onRefresh`), runtime `-XX:AOTCache=app.aot -jar app.jar`.
3. Nothing.

## Decision
Option 2; option 1 rejected. Measured (full profile with Jaeger on PostgreSQL 18, fresh database,
under the lock; start-up `docker run -m 1g`, production mode with H2, 3 runs, same session):

| Image | Ready on `/readyz` | Spring `Started` | Memory after start | Full suite | Peak | k6 p50 / p99 |
|---|---|---|---|---|---|---|
| JarLauncher (before) | 16.6 / 15.0 / 14.9 s | 13.4-14.5 s | 360-383 MiB | 379/379 in 465 s | 921 MiB | 1.10 / 1.88-1.94 ms |
| + `MALLOC_ARENA_MAX=2` | not measured | | | 379/379 in 463 s | 946 MiB | 1.11-1.13 / 1.89-1.96 ms |
| AOT cache (after) | 8.3 / 7.5 / 7.8 s | 6.0-6.3 s | 309-319 MiB | 379/379 in 461 s | 949 MiB | 0.97-0.99 / 1.63-1.67 ms |

k6: `bench/k6-openapi.js`, 300 req/s for 30 s, two runs each, all 200. `memory.events` max 0 in all.

## Consequences
- Good: start-up about halved; less memory after start; read latency slightly lower.
- Bad: image 591 MB -> 774 MB (the cache is 143 MiB); the peak under the full suite is 28 MiB higher
  (949 MiB, 93 % of the limit; the arena run moved the peak by a similar amount, so it is near the
  run-to-run spread), which leaves about 75 MiB. The cache is tied to the exact JDK and class path:
  any change to the base image or the jar needs the image rebuilt (it is, by `make image`).
- The arena cap freed 75 MiB after the run but not at the peak; not adopted.

## Validation
Full conformance against the image (evidence `evidence/2026-12-21/conformance-L01-jvm-aotcache-postgres.json`);
`-Xlog:aot` shows "Using AOT-linked classes: true". Revisit the 1 GiB limit if the peak grows past 95 %.

## Amendment (2026-12-22): API memory limit 1.25 GiB

After the Spring Boot 4.2.1 bump (E025) the full suite drove the API to 1020 MiB of its 1 GiB limit,
past the 95 % mark set above. Two repeats on the same image confirmed it (1005 and 972 MiB, 98 % and
95 %). Two fixes were measured, one run each, same protocol (full profile with Jaeger on PostgreSQL 18,
fresh database, under the lock, cgroup `memory.peak`, then `bench/k6-openapi.js` 300 req/s for 30 s
twice); `memory.events` max 0 and 379/379 in every run:

| Configuration | Heap max | Peak / limit | Suite time | k6 p99 (two runs) |
|---|---|---|---|---|
| 1 GiB, `MaxRAMPercentage=50` (repeat 1) | 512 MiB | 1005 / 1024 MiB (98 %) | 465 s | 1.90 / 1.87 ms |
| 1 GiB, `MaxRAMPercentage=50` (repeat 2) | 512 MiB | 972 / 1024 MiB (95 %) | 470 s | 1.93 / 1.88 ms |
| **1.25 GiB, `MaxRAMPercentage=50`** | 640 MiB | **1085 / 1280 MiB (85 %)** | 466 s | **1.92 / 1.85 ms** |
| 1 GiB, `MaxRAMPercentage=40` | 410 MiB | 861 / 1024 MiB (84 %) | 465 s | 1.98 / 1.93 ms |

Both fixes keep the peak under 90 % of their limit. The 1.25 GiB limit is chosen: it has the better
p99 (same as the 1 GiB baseline) and keeps the heap at 50 %, while the 40 % heap was the slowest of
the four. The latency gap is small (about 0.06 ms, within run-to-run spread), and the 1.25 GiB limit
reserves 256 MiB more of the shared laptop's RAM; if RAM becomes the constraint, 1 GiB with
`MaxRAMPercentage=40` is the measured fallback. `compose.yaml` sets `mem_limit: 1280m`; the
Dockerfile keeps `MaxRAMPercentage=50`; the native override keeps 1 GiB (peak 517 MiB). Evidence:
`evidence/2026-12-22/conformance-L01-jvm-{rep1,rep2,mem125,ram40}-postgres.json`.

## Amendment 2 (2026-12-22): G1 at 1 GiB

Status: Accepted (decision delegated by Miguel, 2026-12-22).

Below 1792 MiB and 2 CPUs JVM ergonomics picks SerialGC, which keeps the whole heap committed. G1 was
measured on the wave 3 image (ADR-0011), same protocol as the first amendment, 379/379 and
`memory.events` max 0 in every run:

| Configuration | Peak / limit | Suite time | k6 p99 (two runs) |
|---|---|---|---|
| SerialGC, 1.25 GiB (run 1, host busy with another line's build) | 1187 / 1280 MiB (93 %) | 625 s | 5.73 / 5.62 ms |
| SerialGC, 1.25 GiB (run 2) | 1170 / 1280 MiB (91 %) | 468 s | 2.19 / 1.88 ms |
| G1, 1.25 GiB | 717 / 1280 MiB (56 %) | 559 s | 1.95 / 1.94 ms |
| **G1, 1 GiB** | **765 / 1024 MiB (75 %)** | **483 s** | **1.95 / 1.89 ms** |

On the wave 3 image SerialGC went past 90 % of 1.25 GiB, while G1 returns unused heap and stayed at
56-75 %. Latency is the same within run-to-run spread, and the suite time follows host load (the
other lines share the laptop), not the collector. The JDK AOT cache still loads under G1 ("Using
AOT-linked classes: true"; only the archived heap objects are relocated instead of mapped); container
start under G1 was 7.8-9.7 s against 7.1-9.2 s for Serial, inside the same drift. Chosen: G1 in the
Dockerfile (`-XX:+UseG1GC` in `JAVA_TOOL_OPTIONS`) and `mem_limit: 1g` back in compose.yaml: lower
peak, 256 MiB less RAM reserved. Evidence: `evidence/2026-12-22/conformance-L01-jvm-{w3serial,w3serial2,w3g1,w3g1x1g}-postgres.json`.
