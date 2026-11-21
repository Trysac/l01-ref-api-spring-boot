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
| D1 | Integration tests on PostgreSQL 18 with Testcontainers (tag `docker`) | S1 | inline | needs-miguel (authorize Docker; estimated RAM: 1.5 GB) | |
| D2 | `compose.yaml` stack (app + PostgreSQL 18) and the full suite against it, incl. `FOR UPDATE` and `SKIP LOCKED` on Postgres | S1 | inline | needs-miguel (authorize Docker; estimated RAM: 2 GB) | |
| D3 | OCI image with `bootBuildImage` (Paketo), Trivy scan, native image with GraalVM 25 | S1 | inline | needs-miguel (authorize Docker; estimated RAM: 4 GB for the native build) | |
| D4 | OWASP ZAP API scan against the compose stack | S1 | inline | needs-miguel (authorize Docker; estimated RAM: 2 GB) | |
