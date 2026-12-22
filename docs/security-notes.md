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

## Wave 3 sweep (2026-12-22)

Accepted (decision delegated by Miguel, 2026-12-22): every finding with a fix is fixed; the only
accepted residue is Medium/Low without an upstream fix (ADR-0011). Tools: Trivy 0.77.0 (container
limited to 1 GiB, shared vulnerability DB), all severities.

| Scope | Before | After |
|---|---|---|
| Gradle dependencies, prod and dev (193 coordinates; temporary `gradle.lockfile` from `./gradlew dependencies`, scanned with `trivy fs --include-dev-deps`, not committed) | 0 | 0 |
| `trivy fs` on tracked files (vuln, secret, misconfig) | 1 Low misconfig (DS-0026, no `HEALTHCHECK`) | 0 |
| JVM image `aforo-l01:docker-phase` | 9 Medium with a fix; 43 Medium, 5 Low without | 0 with a fix; 43 Medium, 5 Low without |
| Native image `aforo-l01:native` | 5 High and 1 Medium with a fix (Go stdlib in the Paketo CA helper); 25 Medium without | 0 with a fix; 25 Medium without |

Critical and High: 0 in the shipped images and in fs after the fixes. Not shipped: the Paketo JVM
comparison image (`./gradlew bootBuildImage` -> `aforo-l01:paketo`, not built or run by compose,
`make` or CI) keeps CVE-2026-97044 (High) and CVE-2026-97047 (Medium) in golang.org/x/net 0.63.0
inside the `jvm-vendors` buildpack helper (newest release 1.3.0); fixed in x/net 0.64.0, waiting for
a Paketo release. It is not to be run or published until then (ADR-0011).

### Accepted residue: JVM image (48 package findings, Ubuntu 24.04, no fixed version published)

| Severity | Package (installed) | CVE IDs |
|---|---|---|
| Medium | `dash` 0.5.12-6ubuntu5 | CVE-2026-102473, CVE-2026-102474 |
| Medium | `gcc-14-base` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `libc-bin` 2.39-0ubuntu8.13 | CVE-2026-121757, CVE-2026-145112, CVE-2026-146837, CVE-2026-146838 |
| Medium | `libc6` 2.39-0ubuntu8.13 | CVE-2026-121757, CVE-2026-145112, CVE-2026-146837, CVE-2026-146838 |
| Medium | `libexpat1` 2.6.1-2ubuntu0.9 | CVE-2025-66382 |
| Medium | `libgcc-s1` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `libgnutls30t64` 3.8.3-1.1ubuntu3.6 | CVE-2026-127039, CVE-2026-127040, CVE-2026-67693, CVE-2026-88647, CVE-2026-88648, CVE-2026-95184, CVE-2026-95210 |
| Medium | `libssl3t64` 3.0.13-0ubuntu3.18 | CVE-2026-120666, CVE-2026-121481, CVE-2026-95690 |
| Medium | `libstdc++6` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `locales` 2.39-0ubuntu8.13 | CVE-2026-121757, CVE-2026-145112, CVE-2026-146837, CVE-2026-146838 |
| Medium | `openssl` 3.0.13-0ubuntu3.18 | CVE-2026-120666, CVE-2026-121481, CVE-2026-95690 |
| Low | `gpgv` 2.4.4-2ubuntu17.7 | CVE-2026-105712 |
| Low | `libsystemd0` 255.4-1ubuntu8.19 | CVE-2026-40228 |
| Low | `libudev1` 255.4-1ubuntu8.19 | CVE-2026-40228 |
| Low | `login` 1:4.13+dfsg1-4ubuntu3.4 | CVE-2024-56433 |
| Low | `passwd` 1:4.13+dfsg1-4ubuntu3.4 | CVE-2024-56433 |

### Accepted residue: native image (25 package findings, Paketo run image, Ubuntu 24.04, no fixed version published)

| Severity | Package (installed) | CVE IDs |
|---|---|---|
| Medium | `libatomic1` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `libc6` 2.39-0ubuntu8.13 | CVE-2026-121757, CVE-2026-145112, CVE-2026-146837, CVE-2026-146838 |
| Medium | `libgcc-s1` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `libssl3t64` 3.0.13-0ubuntu3.18 | CVE-2026-120666, CVE-2026-121481, CVE-2026-95690 |
| Medium | `libstdc++6` 14.2.0-4ubuntu2~24.04.2 | CVE-2026-114690, CVE-2026-114691, CVE-2026-115455, CVE-2026-115456, CVE-2026-125709 |
| Medium | `openssl` 3.0.13-0ubuntu3.18 | CVE-2026-120666, CVE-2026-121481, CVE-2026-95690 |

Reason for every row: Ubuntu has published no fixed package for noble yet (Trivy reports no fixed
version); the packages belong to the base OS (glibc, GCC runtime, OpenSSL, GnuTLS, shell, login
tools; the API does TLS with Java's own stack, not OpenSSL or GnuTLS); and `apt-get upgrade` at build time
(JVM image) and the current run image (native) already pick up every published fix. They are
re-checked by the Trivy scan of each new image; a smaller base (Alpine/distroless) was not taken
for Medium/Low only (ADR-0011).
