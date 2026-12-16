# Security notes (closure 2026-12-16)

Scans run on the closure checkout (fresh clone of `main`), all from the main PC.

| Tool | Scope | Result |
|---|---|---|
| gitleaks 8.30.1 | full git history (`gitleaks git`) | no leaks found |
| semgrep 1.180.0 `p/default` | whole tree | 2 findings, both accepted below |
| osv-scanner 2.6.0 | Gradle dependency graph (`runtimeClasspath` + `testRuntimeClasspath`, 172 coordinates) | 5 advisories on `org.bouncycastle:bcprov-jdk18on` 1.82, fixed (see below) |
| Trivy (image, config) | not run | needs Docker and the Linux image; listed under Falta (Miguel) |

osv-scanner has no lockfile to read because Gradle does not write one here. The coordinates were
taken from `./gradlew dependencies` and written to a temporary `gradle.lockfile` that was scanned
and deleted; it is not committed.

## Fixed

- `org.bouncycastle:bcprov-jdk18on` 1.82 -> 1.85 in `build.gradle.kts` (direct dependency, used by
  `Argon2PasswordHasher`). Fixes GHSA-574f-3g2m-x479, GHSA-9pwp-9qqc-pr26, GHSA-c3fc-8qff-9hwx,
  GHSA-p93r-85wp-75v3 and GHSA-qp49-qgx5-5m26 (fixed versions 1.84 / 1.85 per OSV). `make ci`
  was re-run after the bump (see the journal entry of 2026-12-16).

## Accepted findings

- `python.lang.security.audit.dynamic-urllib-use-detected` at `scripts/conformance.py` (readiness
  probe). The URL is built from the loopback address and a fixed port of the app that the script
  starts itself; no user input reaches it. Dev tooling only, not part of the shipped service.
- `use-defused-xml-parse` at `scripts/run_ci.py` (`ET.parse` of JUnit reports). The files are the
  JUnit XML that Gradle just wrote into this repo's `build/` folder; they are not external input.
  Dev tooling only.

## Not covered

- Container image scan, ZAP and Linux CI: see `STATE.md`, section "Falta (Miguel)".
