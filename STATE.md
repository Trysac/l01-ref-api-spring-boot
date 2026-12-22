# Aforo API Spring Boot — state

Last update: 2026-12-21 (wave 2 item 8: native 379/379 on PostgreSQL with OTLP, MALLOC_ARENA_MAX measured and rejected, JDK AOT cache adopted, devcontainer built; repo is PUBLIC)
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
- 2026-12-21 (backlog item 8): native image 379/379 on PostgreSQL 18 (peak 517 MiB) with OTLP traces
  in Jaeger after E022 (ADR-0009); `MALLOC_ARENA_MAX=2` did not lower the peak (946 vs 921 MiB), not
  adopted; JDK AOT cache halves JVM start-up (ready 7.5-8.3 s vs 13.4-16.6 s, ADR-0010); devcontainer
  built and started with the devcontainer CLI (E024). Trivy on the AOT image found 1 Critical
  (Tomcat 11.0.27, E025); fixed by Spring Boot 4.2.1 (Tomcat 11.0.30): 0 Critical, 0 High. Proposals below.

## Proposals (bigger improvements, not done)
- **Open, above the ADR-0010 threshold**: after Boot 4.2.1 the JVM API peaked at 1020 MiB of its
  1 GiB limit in the full suite (no limit hit: `memory.events` max 0; 921-949 MiB before). One run
  only, so it may be spread or the new Hibernate/Framework patch. Next: repeat the run, and if it
  holds, either 1.25 GiB for the API or `MaxRAMPercentage=40` (measure both, laptop RAM is shared).
- JVM GC in the 1 GiB container: the JVM picks SerialGC by ergonomics (under the server-class
  threshold), so the 512 MiB heap stays fully committed and pauses are single-threaded on a 16-CPU
  host. Proposal: measure `-XX:+UseG1GC` (and G1 with `-XX:MaxRAMPercentage=40`) with the same
  protocol (full suite peak, k6 p99, race layer time) before changing the limit; NMT
  (`-XX:NativeMemoryTracking=summary`) to split the ~400 MiB of native memory. One lock session.
- Native image OTLP metrics: the Micrometer OTLP registry is still switched by properties in `main`
  (JVM only). Same pattern as ADR-0009 (an always-present registry gated at run time) if native
  metrics are wanted; Jaeger does not take metrics, so it needs a collector to verify.
- Native image, 5 High with a fix (Go stdlib 1.27.4 in the Paketo `ca-certificates` helper of the
  pinned run image): bump the builder and run image pins to a release built with Go 1.27.5, then
  rebuild the native image (~10 min, ~9 GB RAM) and rescan. Not our code.
- Paketo JVM image: add an equivalent training-run cache (check what the pinned buildpack
  supports) if the Paketo image is ever preferred over the Dockerfile one.

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | done (344/344, v1.0.0) | `make ci && make e2e` |
| B3 | Contract 1.1.0 (#15-#18 changed, #7 pinned) | done (350/350, v1.0.1) | `make ci && make e2e` |
| B4 | Contract 2.0.0 (uniform invitations RN-15, #16 erratum) | done (379/379, v1.1.0) | `make ci && make e2e` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | D1-D6 done; API 1 GB / heap 50 % (379/379, peak 921 MiB; with AOT cache 949 MiB, ready ~7.8 s); native 379/379 on PostgreSQL, peak 517 MiB, OTLP; devcontainer built (D7); GHCR needs-miguel | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
