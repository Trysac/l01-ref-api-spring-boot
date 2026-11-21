# Aforo API Spring Boot — state

Last update: 2026-11-21 (v1.0.0 released; full conformance 344/344; repo private pending author-email decision)
Phase: F6 — Released 1.0.0; publication and Docker phase wait on Miguel

## Waiting on Miguel
- Decide commit author email and local-path history before making the repo public (since 2026-11-21; ref odd/tasks/l01-aforo-api.md T9)
- Review ADRs tagged revisable-por-miguel (since 2026-11-21; ref T10)
- Authorize Docker for PostgreSQL 18 integration tests, compose stack, images and ZAP (since 2026-11-20; ref odd/tasks/docker-phase.md D1-D4)

## Blocked
none

## Next step
- Next on the R1 line: L04 (Go / Gin). Docker phase D1-D7 when authorized.

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | done (344/344, v1.0.0) | `make ci && make e2e` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | needs-miguel (authorize Docker) | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
