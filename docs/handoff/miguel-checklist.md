# Miguel checklist — l01-ref-api-spring-boot

## Estado: CERRADO EN CÓDIGO (2026-12-16)

Código completo y verificado en local (make ci verde: 420 pruebas, conformidad rápida 273/273, gitleaks limpio). Lo que sigue solo lo puede hacer Miguel.

## Falta (Miguel)

- [x] CI en Linux — `make setup && make ci` en verde el 2026-12-22 (clon limpio de 8caab4b, Ubuntu 24.04 en WSL2, Temurin 25.0.5.1): 425 pruebas (152 Gradle + 273 de conformidad), 0 fallos, 0 omitidas; las de etiqueta `docker` quedan fuera sin Docker (`make test-postgres`, no ejecutado). Antes hubo que corregir el modo de `gradlew` y el origen de la spec en `make spec`
- [ ] Escaneo Trivy de la imagen y del repositorio — `docker run --rm -v "$PWD:/w" aquasec/trivy:latest fs /w` y sobre la imagen construida — requiere Docker y su autorización
- [ ] Fase Docker: PostgreSQL 18, compose, imagen y ZAP — ver odd/tasks/docker-phase.md D1-D4 — la autorización de ejecución de contenedores de larga duración es de Miguel
- [ ] Revisión independiente pendiente — la lanza la sesión padre; este repo no incluye `docs/review/independent-review-*.md` — la revisión debe venir de un revisor distinto
- [ ] Preparación de publicación: licencia (MIT o Apache-2.0), decidir si reescribir historial o publicar sin historial — ver odd/tasks/public-prep.md P4-P6 — la visibilidad y la licencia son decisión de Miguel (el repo ya es PUBLIC; no se cambió)
- [ ] Revisar los ADR marcados revisable-por-miguel — ver odd/tasks/l01-aforo-api.md T10 — criterio de autor

Everything that only Miguel can do, in order. The API is complete and passes the full Aforo
conformance suite on local-lite (H2); nothing below blocks L04 and the other twins.

## Keys and accounts
1. **None for local-lite.** A deployment with PostgreSQL needs `AFORO_SECRET_KEY` (32 random
   bytes, base64) so stored webhook secrets survive restarts; the app refuses to start without
   it outside test mode.

## Publication
2. **Commit author email and history (same decision as r1-aforo-spec).** Every commit carries
   the machine's personal/institutional email, and early commits contain the local Windows user
   name in paths (`Makefile`, `gradle.properties`, `scripts/conformance.py`; fixed in later
   commits). Options: a. accept and publish; b. rewrite authorship (and optionally those
   paths) with `git filter-repo`, then force push; c. publish a single-commit history from the
   release tree. Then:
   `gh repo edit Trysac/l01-ref-api-spring-boot --visibility public --accept-visibility-change-consequences`.
   Verify: `git log --format='%ae' | sort -u`.

## Docker phase (`odd/tasks/docker-phase.md` D1-D7)
3. **Authorize Docker** (≈ 2 GB for PostgreSQL 18 + app, 4 GB for the native build).
   Then the agent runs Testcontainers tests, the compose stack with the full suite on
   PostgreSQL (`FOR UPDATE`, `SKIP LOCKED`, partial index), images, ZAP and lock sampling.
4. **GHCR publish** (D7): a token with `write:packages`.

## Reviews
5. **ADRs tagged `revisable-por-miguel`**: 0002 (hand-written controllers instead of
   openapi-generator), 0003 (JVM first, native deferred), 0004 (versions and local-lite),
   0005 (servlet filters instead of Spring Security), 0007 (own problem writer, derived
   counters).
6. **Spec issues filed by the pilot** on `Trysac/r1-aforo-spec` (#1–#18): decide which go
   into spec 1.0.1 (clarifications) or 1.1 (behavior changes).
