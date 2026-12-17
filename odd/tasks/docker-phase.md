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
| D1 | Integration tests on PostgreSQL 18 with Testcontainers (tag `docker`) | S1 | inline | done (PostgresLockingTest 2/2; full suite on PostgreSQL 150/150; E014) | df376b6 |
| D2 | `compose.yaml` stack (app + PostgreSQL 18) and the full suite against it, incl. `FOR UPDATE` and `SKIP LOCKED` on Postgres | S1 | inline | done (full conformance 379/379 against compose on PostgreSQL 18, incl. the 300-client race) | this commit |
| D3 | OCI image with `bootBuildImage` (Paketo), Trivy scan, native image with GraalVM 25 | S1 | inline | partial: Dockerfile image (Temurin JRE, 591 MB) with Trivy image 0 High/Critical after E016 and fs 0; needs-miguel: `bootBuildImage` (Paketo builder ~1.5 GB of images) and the GraalVM 25 native build (4 GB RAM, large builder image) not run, C: was below the 20 GB disk rule (19 GB free, no new pulls) — run them after Docker's disk is compacted | this commit |
| D4 | OWASP ZAP API scan against the compose stack | S1 | inline | done (ZAP 0 High, 0 Medium, 1 Low: CORP header) | this commit |
| D5 | Compose extras: webhook receiver and Jaeger; OTLP exporter wired to Jaeger | S1 | inline | done (Jaeger 2.11 in profile `full`; OTLP traces of service aforo-l01 checked) | this commit |
| D6 | Lock contention sampling (`pg_stat_activity`) during the 300-client race on PostgreSQL | S1 | inline | done (1,246 samples; at most 19 backends waiting on row locks) | this commit |
| D7 | Publish images to GHCR and a devcontainer for Codespaces | S1 | user | needs-miguel (authorize Docker and a write:packages token) | |
