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

## Image

`make image` builds the boot jar on the host and packages it (layers unpacked, JRE only, user 10001).
Building inside the container was dropped (E013). Measured: `aforo-l01:docker-phase` 588 MB
(`docker image inspect` size).

## Incident: disk full (E015)

At 13:34 drive C: reached 0 bytes free while six agents built images without pruning; the Docker
engine DB was corrupted and Miguel approved wiping all Docker data. Rule since then: `df -h /c` before
every build, pull or heavy test; at least 20 GB free or do not start; prune own images and build cache
after each step; remove built images at teardown.
