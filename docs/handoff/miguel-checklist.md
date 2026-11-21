# Miguel checklist — l01-ref-api-spring-boot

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
