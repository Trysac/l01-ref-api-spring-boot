# Aforo API Spring Boot — state

Last update: 2026-12-16 (closure v1.1.1; full conformance 379/379 on 993dac7; make ci green on the closure checkout; repo is PUBLIC)
Phase: F6 — Released 1.1.1 (contract 2.0.0); closed in code, remaining items under Falta (Miguel)

## Estado: CERRADO EN CÓDIGO (2026-12-16)

Código completo y verificado en local (make ci verde: 420 pruebas, conformidad rápida 273/273, gitleaks limpio). Lo que sigue solo lo puede hacer Miguel.

## Falta (Miguel)

- [ ] CI en Linux — ejecutar `make setup && make spec && make ci` en una máquina Linux (o CI de Linux de Miguel) — no hay WSL Ubuntu en el PC principal y no se usa Actions
- [x] Escaneo Trivy de la imagen y del repositorio (2026-12-17: imagen 0 High/Critical tras E016, fs 0; docs/docker-phase.md) — `docker run --rm -v "$PWD:/w" aquasec/trivy:latest fs /w` y sobre la imagen construida — requiere Docker y su autorización
- [x] Fase Docker: PostgreSQL 18, compose, imagen y ZAP (2026-12-17; quedan Paketo y nativa de D3) — ver odd/tasks/docker-phase.md D1-D4 — la autorización de ejecución de contenedores de larga duración es de Miguel
- [ ] Revisión independiente pendiente — la lanza la sesión padre; este repo no incluye `docs/review/independent-review-*.md` — la revisión debe venir de un revisor distinto
- [ ] Preparación de publicación: licencia (MIT o Apache-2.0), decidir si reescribir historial o publicar sin historial — ver odd/tasks/public-prep.md P4-P6 — la visibilidad y la licencia son decisión de Miguel (el repo ya es PUBLIC; no se cambió)
- [ ] Revisar los ADR marcados revisable-por-miguel — ver odd/tasks/l01-aforo-api.md T10 — criterio de autor

## Blocked
none

## Next step
- Contract 2.0.0 done (spec issue #3 fixed by uniform invitations). Docker phase authorized 2026-12-17: D1, D2 (379/379 on compose), D4 (ZAP 0 High/Medium), D5, D6 done; D3 image + Trivy + Paketo + native done; API memory 1 GB; see docs/docker-phase.md.

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | done (344/344, v1.0.0) | `make ci && make e2e` |
| B3 | Contract 1.1.0 (#15-#18 changed, #7 pinned) | done (350/350, v1.0.1) | `make ci && make e2e` |
| B4 | Contract 2.0.0 (uniform invitations RN-15, #16 erratum) | done (379/379, v1.1.0) | `make ci && make e2e` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | D1, D2, D4, D5, D6 done; API memory 1 GB / heap 50 % (379/379, peak 919 MiB); D3 done (Paketo JVM and native: 273/273 fast, ready ~1.4 s); devcontainer written; GHCR needs-miguel | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
