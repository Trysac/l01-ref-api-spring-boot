# Aforo API Spring Boot — state

Last update: 2026-11-21 (v1.1.0 follows contract 2.0.0; full conformance 379/379 on 993dac7; repo private pending author-email decision)
Phase: F6 — Released 1.1.0 (contract 2.0.0); publication and Docker phase wait on Miguel

## Waiting on Miguel
- Public preparation: choose licence (MIT kept or Apache-2.0), choose history rewrite or publish without history, then decision 4 to make the repo public (since 2026-12-01; ref odd/tasks/public-prep.md P4-P6)
- Decide commit author email and local-path history before making the repo public (since 2026-11-21; ref odd/tasks/l01-aforo-api.md T9)
- Review ADRs tagged revisable-por-miguel (since 2026-11-21; ref T10)
- Authorize Docker for PostgreSQL 18 integration tests, compose stack, images and ZAP (since 2026-11-20; ref odd/tasks/docker-phase.md D1-D4)

## Blocked
none

## Next step
- Contract 2.0.0 done (spec issue #3 fixed by uniform invitations). Docker phase D1-D7 when authorized.

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | done (344/344, v1.0.0) | `make ci && make e2e` |
| B3 | Contract 1.1.0 (#15-#18 changed, #7 pinned) | done (350/350, v1.0.1) | `make ci && make e2e` |
| B4 | Contract 2.0.0 (uniform invitations RN-15, #16 erratum) | done (379/379, v1.1.0) | `make ci && make e2e` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | needs-miguel (authorize Docker) | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
