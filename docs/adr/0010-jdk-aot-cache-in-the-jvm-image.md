# ADR-0010: JDK 25 AOT cache in the JVM image; no malloc arena cap

- Status: accepted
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
