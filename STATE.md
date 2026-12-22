# Aforo API Spring Boot — state

Last update: 2026-12-21 (wave 2 item 8: native 379/379 on PostgreSQL with OTLP, MALLOC_ARENA_MAX measured and rejected, JDK AOT cache adopted, devcontainer built; repo is PUBLIC)
Phase: F6 — Released 1.1.1 (contract 2.0.0); closed in code, remaining items under Falta (Miguel)

## Estado: CERRADO EN CÓDIGO (2026-12-16)

Código completo y verificado en local (make ci verde: 420 pruebas, conformidad rápida 273/273, gitleaks limpio). Lo que sigue solo lo puede hacer Miguel.

## Falta (Miguel)

- [x] CI en Linux — `make setup && make ci` en verde el 2026-12-22 (clon limpio de 8caab4b, Ubuntu 24.04 en WSL2, Temurin 25.0.5.1): 425 pruebas (152 Gradle + 273 de conformidad), 0 fallos, 0 omitidas; las de etiqueta `docker` quedan fuera sin Docker (`make test-postgres`, no ejecutado). Antes hubo que corregir el modo de `gradlew` y el origen de la spec en `make spec`
- [x] Escaneo Trivy de la imagen y del repositorio (2026-12-17: imagen 0 High/Critical tras E016, fs 0; docs/docker-phase.md) — `docker run --rm -v "$PWD:/w" aquasec/trivy:latest fs /w` y sobre la imagen construida — requiere Docker y su autorización
- [x] Fase Docker: PostgreSQL 18, compose, imagen y ZAP (2026-12-17; quedan Paketo y nativa de D3) — ver odd/tasks/docker-phase.md D1-D4 — la autorización de ejecución de contenedores de larga duración es de Miguel
- [ ] Revisión independiente pendiente — la lanza la sesión padre; este repo no incluye `docs/review/independent-review-*.md` — la revisión debe venir de un revisor distinto
- [ ] Preparación de publicación: licencia (MIT o Apache-2.0), decidir si reescribir historial o publicar sin historial — ver odd/tasks/public-prep.md P4-P6 — la visibilidad y la licencia son decisión de Miguel (el repo ya es PUBLIC; no se cambió)
- [ ] Revisar los ADR marcados revisable-por-miguel — ver odd/tasks/l01-aforo-api.md T10 — criterio de autor

## Blocked
none

## Next step
- Contract 2.0.0 done (spec issue #3 fixed by uniform invitations). Docker phase authorized 2026-12-17: D1, D2 (379/379 on compose), D4 (ZAP 0 High/Medium), D5, D6 done; D3 image + Trivy + Paketo + native done; API 1 GiB with G1 since 2026-12-22 (ADR-0010 amendment 2); wave 3 sweep 2026-12-22: 0 Critical/High and 0 findings with a fix in fs, dependencies and both images (ADR-0011, residue by ID in docs/security-notes.md); see docs/docker-phase.md.
- 2026-12-21 (backlog item 8): native image 379/379 on PostgreSQL 18 (peak 517 MiB) with OTLP traces
  in Jaeger after E022 (ADR-0009); `MALLOC_ARENA_MAX=2` did not lower the peak (946 vs 921 MiB), not
  adopted; JDK AOT cache halves JVM start-up (ready 7.5-8.3 s vs 13.4-16.6 s, ADR-0010); devcontainer
  built and started with the devcontainer CLI (E024). Trivy on the AOT image found 1 Critical
  (Tomcat 11.0.27, E025); fixed by Spring Boot 4.2.1 (Tomcat 11.0.30): 0 Critical, 0 High. Proposals below.

## Proposals (bigger improvements, not done)
- JVM native memory: NMT (`-XX:NativeMemoryTracking=summary`) to split the ~400 MiB outside the
  heap (G1 measured and adopted 2026-12-22, ADR-0010 amendment 2).
- Native image OTLP metrics: the Micrometer OTLP registry is still switched by properties in `main`
  (JVM only). Same pattern as ADR-0009 (an always-present registry gated at run time) if native
  metrics are wanted; Jaeger does not take metrics, so it needs a collector to verify.
- Paketo JVM comparison image (not shipped): 1 High + 1 Medium in the `jvm-vendors` helper
  (x/net 0.63.0); rebuild and rescan when Paketo releases it with x/net >= 0.64.0 (ADR-0011).
- Runtime certificate bindings in the Paketo images: the CA helper is disabled (ADR-0011); turn it
  back on only with a `ca-certificates` buildpack built with Go >= 1.27.5, and rescan.
- Paketo JVM image: add an equivalent training-run cache (check what the pinned buildpack
  supports) if the Paketo image is ever preferred over the Dockerfile one.

## Blocks
| Block | Content | Status | Verify |
|---|---|---|---|
| B1 | Full Aforo contract 1.0.0 in Spring Boot, green on the conformance suite | done (344/344, v1.0.0) | `make ci && make e2e` |
| B3 | Contract 1.1.0 (#15-#18 changed, #7 pinned) | done (350/350, v1.0.1) | `make ci && make e2e` |
| B4 | Contract 2.0.0 (uniform invitations RN-15, #16 erratum) | done (379/379, v1.1.0) | `make ci && make e2e` |
| B2 | Docker phase: PostgreSQL 18, compose, images, ZAP | D1-D6 done; API 1 GiB / G1 / heap 50 % (379/379, peak 765 MiB = 75 %; SerialGC needed 1.25 GiB), AOT cache ready ~8-10 s; native 379/379 on PostgreSQL, peak 443 MiB, OTLP; wave 3 vulnerabilities 0 fixable left (ADR-0011); devcontainer built (D7); GHCR needs-miguel | `docker compose up -d --wait` |

## Ports
| Port | Use |
|---|---|
| 20180 | API in test mode (`make run`, conformance target) |
| 20181 | API without test mode (conformance `--non-test-target`) |
