# l01-ref-api-spring-boot — agent instructions

Tracking: follow seguimiento-v2 (Trysac/00c-mirador/standard/seguimiento-v2.md).
Keep mirador.yaml, STATE.md and odd/tasks/*.md in that exact shape; update them in the same
commit that changes the state. Anything that needs Miguel is `needs-miguel`, never a note
inside `done`. No secrets or client data in these files.

## What this repo is
Aforo API (R1 family) in Java 25 / Spring Boot 4, the pilot implementation of the contract
in `r1-aforo-spec` (consumed read-only from a local clone pinned to `v1.1.0` in
`.aforo-spec/`, created by `make spec`). Concurrency strategy: pessimistic row lock
(`SELECT … FOR UPDATE`) on the event row.

## Rules
- No Docker in this phase (protocol §3.0): local-lite runs on H2 in PostgreSQL mode with the
  same Flyway migrations; PostgreSQL-only work goes to `odd/tasks/docker-phase.md`.
- Gradle: always `--no-daemon --max-workers=2` (the Makefile does it). JDK from
  `~/.jdks/corretto-25.0.3` via `JAVA_HOME`; never install a JDK globally.
- Ports: only `20100–20199` on `127.0.0.1` (20180 test mode, 20181 without test mode).
- Every change updates `devlog/` in the same commit (protocol §4). Conventional Commits in
  English, no AI attribution lines. Validation is local: `make ci` (pre-push hook).
- Spec ambiguities are reported as issues on `Trysac/r1-aforo-spec` (pilot duty), never
  fixed by editing that repo from here.
