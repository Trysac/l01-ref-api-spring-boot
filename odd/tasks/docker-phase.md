# Docker phase

Objective: Run every check that needs containers once Miguel authorizes Docker for this repo.
Branch: `main`
Delivery: direct merge to main after local `make ci`
Runner: `AFORO_WITH_DOCKER=true make test && docker compose up -d --wait && make conformance`

## Specs
- S1 Protocol §3.0.5: every task that needs Docker is listed here as `needs-miguel` with the RAM estimate.

## Tasks
| ID | Task | Specs | Route | Status | Commit |
|---|---|---|---|---|---|
| D1 | Integration tests on PostgreSQL 18 with Testcontainers (tag `docker`) | S1 | inline | done (PostgresLockingTest 2/2; full suite on PostgreSQL 150/150; E014) | this commit |
| D2 | `compose.yaml` stack (app + PostgreSQL 18) and the full suite against it, incl. `FOR UPDATE` and `SKIP LOCKED` on Postgres | S1 | inline | in-progress (Docker authorized 2026-12-17; paused 13:34 by the disk-full incident E015, resumed after Miguel wiped Docker data) | |
| D3 | OCI image with `bootBuildImage` (Paketo), Trivy scan, native image with GraalVM 25 | S1 | inline | in-progress (Docker authorized 2026-12-17; paused 13:34 by the disk-full incident E015, resumed after Miguel wiped Docker data) | |
| D4 | OWASP ZAP API scan against the compose stack | S1 | inline | in-progress (Docker authorized 2026-12-17; paused 13:34 by the disk-full incident E015, resumed after Miguel wiped Docker data) | |
| D5 | Compose extras: webhook receiver and Jaeger; OTLP exporter wired to Jaeger | S1 | inline | in-progress (Docker authorized 2026-12-17; paused 13:34 by the disk-full incident E015, resumed after Miguel wiped Docker data) | |
| D6 | Lock contention sampling (`pg_stat_activity`) during the 300-client race on PostgreSQL | S1 | inline | in-progress (Docker authorized 2026-12-17; paused 13:34 by the disk-full incident E015, resumed after Miguel wiped Docker data) | |
| D7 | Publish images to GHCR and a devcontainer for Codespaces | S1 | user | needs-miguel (authorize Docker and a write:packages token) | |
