# ADR-0003: JVM first; GraalVM native image measured in the Docker phase

- Status: accepted
- Amended by: ADR-0010 (JDK AOT cache in the JVM image)
- Date: 2026-11-20
- Tags: revisable-por-miguel

## Context and problem statement
The sheet wants two start-up profiles on the scoreboard, JVM (JIT) and native (GraalVM 25,
`nativeCompile`), the native one as "dato extra (no requisito de conformidad)". No GraalVM is
installed, nothing may be installed globally, and Docker (Paketo native builder) is not
authorized yet.

## Decision
Ship and measure the JVM profile now. The native image is task D3 of the Docker phase; if the
Hibernate 7 hints cost more than a small epic, it is published as "not measured", as the sheet
allows.

## Consequences
- Good: conformance and the JVM numbers do not wait for Docker.
- Bad: the scoreboard row lacks the native start-up and RSS until D3.
