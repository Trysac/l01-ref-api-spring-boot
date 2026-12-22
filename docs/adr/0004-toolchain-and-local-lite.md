# ADR-0004: Toolchain versions, local-lite on H2 and a pinned spec checkout

- Status: accepted
- Date: 2026-11-20
- Tags: revisable-por-miguel

## Context and problem statement
Protocol §3.0 forbids Docker; the machine has no global JDK; wave 2 §2.8 says the latest
stable version wins over the sheet. The conformance suite writes evidence inside its own
checkout, and this repo must only read `r1-aforo-spec`.

## Decision
- **Versions**: Java 25 (Corretto 25.0.3 already present in `~/.jdks`, selected through
  `JAVA_HOME` and `org.gradle.java.installations.paths`), Spring Boot 4.2.0 (the sheet says
  4.0.x; 4.2.0 is the current stable; 4.2.1 since 2026-12-21 for the Tomcat CVE, E025), Gradle 9.7.1 (wrapper, taken from the local cache).
- **local-lite**: H2 in PostgreSQL mode with vendor-specific Flyway folders
  (`db/migration/postgresql` is the real design: `jsonb`, partial unique index; `db/migration/h2`
  mirrors it). PostgreSQL 18 runs in the Docker phase (D1, D2).
- **Spec**: `make spec` clones `r1-aforo-spec` at tag `v2.0.0` (`v1.0.0` until app 1.0.1,
  `v1.1.0` until app 1.1.0) into `.aforo-spec/` (git-ignored; an existing clone is moved with
  `git fetch --depth 1 origin tag v2.0.0 && git checkout v2.0.0`, then `make spec`); the app
  embeds the contract files copied from there and a check fails if they drift. Conformance
  always runs against a frozen spec version (`conformsTo: 2.x` since app 1.1.0).

## Consequences
- Good: everything runs today with no global install; the spec version is explicit.
- Bad: H2 differs from PostgreSQL (no partial index, different `FOR UPDATE` internals); the
  Docker phase is required before claiming PostgreSQL-specific behavior.
