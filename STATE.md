# Aforo API Spring Boot — state

Last update: 2026-11-21 (all 41 operations done; full conformance 344/344; reviews in progress)
Phase: F5 — Hardening: reviews, docs, release

## Waiting on Miguel
- Authorize Docker for PostgreSQL 18 integration tests, compose stack, images and ZAP (since 2026-11-20; ref odd/tasks/docker-phase.md D1-D4)

## Blocked
none

## Next step
- Resolve review findings, README EN/ES, release v1.0.0 (odd/tasks/l01-aforo-api.md T8).

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | in-progress | `make ci` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | needs-miguel (authorize Docker) | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
