# Security review: Aforo API (Spring Boot), 2026-11-21

Independent application-security review before the repository becomes public.

## Scope

- Code: `src/main/java/dev/aforo/**`, `src/main/resources/application.yaml`, the contract copies in
  `src/main/resources/aforo/`, `build.gradle.kts`, the Gradle wrapper, `.gitleaks.toml`, `.gitignore`,
  tracked repository files and commit metadata (HEAD `f36503b`, 8 commits).
- References: `.aforo-spec/docs/spec.md` (1.0.0), `.aforo-spec/docs/security/threat-model.md`,
  `docs/adr/0005-servlet-filters-instead-of-spring-security.md`, `docs/adr/0006-idempotency-and-outbox.md`,
  OWASP API Security Top 10 2023.
- Out of scope: dynamic testing. The application was not started (ports 20180-20181 belong to another
  run) and Docker was not used. ZAP and the black-box SSRF case remain open, as the threat model says.

## Method

| Step | Command or technique | Outcome |
|---|---|---|
| Secret scan | `gitleaks detect --no-banner --redact --source . -v` | 8 commits, ~874 KB scanned, **no leaks found** |
| Allow-list check | read `.gitleaks.toml`; inspected `src/main/resources/aforo/seed-v1.json` | The allow-list covers only the seed path. The seed holds 2 synthetic `whsec_` secrets and no password hashes. The demo password is documented (spec §4). Nothing real is hidden. |
| Commit metadata | `git log --format='%ae' \| sort -u` (and `%ce`) | 1 distinct author/committer address. It is a **real personal (institutional) address**, not a noreply alias (see F-07). |
| Personal data in tracked files | `git ls-files \| xargs grep -lI` for the local user name and absolute home paths | 3 files hit (F-07) |
| Dependencies | `./gradlew --no-daemon --max-workers=2 dependencies --configuration runtimeClasspath` (JDK Corretto 25.0.3) | BUILD SUCCESSFUL. Key versions: Spring Boot 4.2.0, Spring Framework 7.1.0, Tomcat 11.0.27, nimbus-jose-jwt 10.5, bcprov-jdk18on 1.82, json-schema-validator 1.5.9, Jackson 2.21.8 / 3.1.8, H2 2.5.252, PostgreSQL JDBC 42.7.14, Hibernate 7.4.15, Flyway 12.11.0, Logback 1.6.6, SnakeYAML 2.7. No CVE database was queried (offline review, see A-01). |
| Code review | read every filter, the auth and token code, all use cases (BOLA/BFLA grep of every public use-case method against `TenantAccess.member` and the role checks), schema validation, webhook dispatch and SSRF policy, CSV/iCal rendering, error handler and logging | Findings below |
| Mass-assignment check | scripted: each of the 13 request schemas in `openapi.yaml` vs. `additionalProperties: false`; each `body.read("<Schema>")` call site | 13/13 schemas reject unknown properties. All 14 call sites use one of them. |
| Existing evidence (not re-run) | `reports/conformance/junit-security.xml` (local, git-ignored, 2026-11-21 00:24) | 135 tests, 0 failures, 0 errors, 0 skipped |

## Findings

| ID | Severity | OWASP API 2023 | Finding | Evidence | Fix |
|---|---|---|---|---|---|
| F-01 | **major** | API4 Unrestricted resource consumption | **A slow webhook receiver can stall webhook delivery for every tenant.** `HttpRequest.timeout(10 s)` only bounds the wait for the response headers. `BodyHandlers.discarding()` still reads the whole body, with no deadline. `dispatchDue()` waits on every future with `future.get()` and no timeout, and the `@Scheduled(fixedDelay)` poller is a single thread. So a receiver that sends `200` headers and then trickles the body forever blocks every later poll. Any registered user can create an organization (they become its owner) and point a webhook at their own `https` host. Not reproduced (no app start); found by reading the code and the JDK HttpClient timeout semantics. This also breaks spec §3.6: "Any 2xx within 10 s acknowledges". | `infrastructure/webhook/WebhookDispatcher.java:181` (`http.send(..., discarding())`), `:131` (`future.get()`), `:95` (scheduler) | Enforce one overall deadline per attempt: `sendAsync(...).orTimeout(10, SECONDS)`, and cancel on timeout (or use `ofInputStream()`, decide from the status code, and close the stream). Bound `future.get(timeout)` too, so the poller never waits on a single attempt. Add a test with a receiver that trickles its body. |
| F-02 | minor | API8 Security misconfiguration | **A missing `AFORO_SECRET_KEY` fails silently and can halt webhook delivery for every tenant.** Outside test mode, an empty key becomes a random per-process key. On a persistent database, after a restart: webhook secrets can no longer be decrypted, cursors and calendar tokens become invalid. `cipher.decrypt` throws inside the claim transaction. That rolls back the whole oldest-first batch, so the same rows are claimed and fail on every poll, and no tenant's webhook is ever delivered. | `infrastructure/config/CoreBeans.java:75-79`, `infrastructure/webhook/WebhookDispatcher.java:168`, `:110-113` | Refuse to start outside test mode when the key is empty and the datasource is not in-memory H2 (or always outside test mode). Catch decrypt failures per delivery and mark that delivery `failed` (log the subscription id), so one bad row cannot poison the batch. |
| F-03 | minor | API8 | **Responses that show a secret once are cacheable.** Webhook creation returns the signing secret, and calendar-token creation returns the feed token, but both go through `Responses.created`, without `Cache-Control: no-store`. Token pairs get the header (`Responses.tokens`). | `web/api/WebhookController.java:46`, `web/api/AuditCalendarController.java:46`, `web/support/Responses.java:40-63` | Send `Cache-Control: no-store` on both, for example with a `createdNoStore` helper. Add a test assertion. |
| F-04 | minor | API2 Broken authentication / API8 | **Accounts with a known password can be exposed outside test mode.** Local-lite seeds an empty in-memory H2 database even without test mode. That creates owner accounts whose password is the published demo password. The default bind is loopback, but `SERVER_ADDRESS=0.0.0.0` with the default datasource exposes known owner credentials. Only test mode enforces loopback. | `infrastructure/seed/SeedOnStartup.java:34-40`, `infrastructure/config/AforoRuntime.java:33-35` | Seed outside test mode only with an explicit opt-in (for example `AFORO_SEED=true`), or apply the same loopback-only rule whenever the seed is loaded. |
| F-05 | minor | API7 SSRF | **Two gaps remain in the SSRF policy.** (a) DNS is resolved for the check and then again by `HttpClient` when it connects: the rebinding window that ADR-0006 already accepts. (b) `isGlobal` accepts the IPv6 transition prefixes `2002::/16` (6to4) and `2001::/32` (Teredo), which embed IPv4 addresses (including private and loopback ones) where a relay route exists. Redirects are disabled, and the check runs at creation and before every attempt (verified). | `infrastructure/webhook/PublicAddressTargetPolicy.java:69-80`, `:113-131`, `WebhookDispatcher.java:179-181` | Pin the address that passed the check: connect to the checked IP, sending the original `Host` and TLS SNI. Reject `2002::/16`, `2001::/32`, `2001:2::/48`, `2001:10::/28`. Add these to `WebhookUnitTest`. |
| F-06 | minor | API8 (logging) | **Full webhook target URLs are written to the logs** (`WARN` when a target is refused, `DEBUG` on I/O failure). Receiver URLs often carry credentials in the path or query. | `infrastructure/webhook/WebhookDispatcher.java:185`, `:190` | Log the delivery id, subscription id and host only. |
| F-07 | minor (decide before the first public push) | n/a (privacy) | **Personal data in the publishable history.** (a) The single commit author/committer address is a real personal (institutional) address, not a noreply alias. (b) The local Windows user name appears in absolute JDK paths. | `git log --format='%ae'`; `Makefile:4`, `gradle.properties:5`, `scripts/conformance.py:27` | (a) Before publishing, either accept it, or rewrite the history's author and committer to a noreply address (the owner decides; it rewrites all 8 commits). (b) Read `JAVA_HOME` from the environment, or move `org.gradle.java.installations.paths` to the user-level `~/.gradle/gradle.properties`. |
| A-01 | advisory | API8 / supply chain | The build has no dependency-vulnerability scan (no OWASP dependency-check, no Dependabot, no `.github/`). `gradle-wrapper.properties` has no `distributionSha256Sum`. This review did not query a CVE database. | `build.gradle.kts`, `gradle/wrapper/gradle-wrapper.properties` | Add a dependency audit to `make ci` and Dependabot or Renovate once the repo is public. Pin the wrapper distribution checksum. |
| A-02 | advisory | API4 | Rate limits live in memory per process (not shared across instances). Login is throttled per IP only, with no per-account backoff, so IPv6 address rotation gets around it. Rejected bearer tokens (`401`) and `calendar.ics` are never rate-limited. | `infrastructure/ratelimit/FixedWindowRateLimiter.java`, `web/filter/AuthFilter.java:68-80` | Document single-instance limits. Consider a per-account login throttle and an unauthenticated per-IP policy. |
| A-03 | advisory | API2 | JWT: `typ` is not checked. `iss`/`aud` are absent (accepted, F-15..F-23). The ES256 key is generated per process, so a restart invalidates every access token and several instances cannot share tokens. | `infrastructure/security/JwtAccessTokens.java:47-55`, `:80-103` | Document it. Load the key from configuration for multi-instance deployments. |
| A-04 | advisory | API4 | The argon2id verifier takes `m`/`t`/`p` from the stored hash without bounds and never rehashes on a mismatch. Exploiting this needs write access to the database. | `infrastructure/security/Argon2PasswordHasher.java:42-66` | Bound the parameters. Rehash on login when they differ from 19456/2/1. |
| A-05 | advisory | Cryptography | AES-GCM secrets at rest use no AAD, so someone with write access to the database could swap ciphertexts between subscriptions. Sub-keys are `SHA-256(key ‖ label)` rather than HKDF. | `infrastructure/security/AesGcmSecretCipher.java:31-55`, `infrastructure/config/CoreBeans.java:40-48` | Bind the subscription id as AAD. Use HKDF-SHA256 for the purpose keys. |
| A-06 | advisory | API5 / API9 | The `/__test__/*` handlers are always registered. Only `RoutingFilter` hides them. Verified correct: unknown or encoded raw paths answer `404`, and the filter covers `/*`. Still a single layer. | `web/api/TestModeController.java`, `web/filter/RoutingFilter.java:65-69` | Defense in depth: `@ConditionalOnExpression` on test mode for `TestModeController`, `TestUsersService` and `JdbcTestModeOperations` mutations. |
| A-07 | advisory | API8 / API9 | `/metrics` (Prometheus) is unauthenticated (the spec says it SHOULD be restricted at the edge). | `web/api/OperationalController.java:56-60` | State the edge restriction in the deployment docs (Docker phase). |
| A-08 | advisory | API8 | Response hardening is minimal: `X-Content-Type-Options: nosniff` everywhere, `no-store` on token pairs and on the iCal feed. Authenticated JSON responses carry no `Cache-Control`. | `web/filter/CorrelationFilter.java:43`, `web/support/Responses.java` | Consider `Cache-Control: no-store` by default on authenticated `/api/v1` responses. Set HSTS at the TLS edge. |
| A-09 | advisory | API3 / enumeration | The spec mandates behavior that reveals whether an email is registered: `register` answers `409 email-taken` (accepted), and an owner adding a member sees `404` for an unknown email versus `201`/`409` for a known one. | `application/MemberService.java:83-88` | Spec-level. Track it with the accepted advisories. |
| A-10 | advisory | API2 | The calendar token travels in the query string (contract), so it can reach proxy logs and browser history. It has no expiry (accepted). The app's own logs omit the query string (verified). | `application/CalendarService.java:62-64` | Spec-level. Document revocation as the remedy. |

## Controls verified

- **JWT ES256** (`JwtAccessTokens`): accepts only `alg` ES256 with the server's own `kid`. Rejects
  `jwk`, `jku`, `x5u`, `x5c` and `crit` headers. `alg: none` fails parsing. Requires `exp`, `iat`,
  `jti` and `sub`. `exp` and `iat` (60 s skew) are checked against the business clock. The key is a
  P-256 key from `ECKeyGenerator`. The subject must still exist (`Authenticator`).
- **Fixed clock**: `AFORO_CLOCK_FIXED` is honored only in test mode, and ignored with a warning
  otherwise (`CoreBeans.businessClock`; `NonTestModeApiTest`).
- **Refresh tokens**: 32 random bytes, stored as SHA-256, 14-day TTL. Each token is used under a row
  lock (`lockByHash`). Reusing a rotated token revokes the whole family (`refresh-reused`). Revoked or
  expired tokens answer `401 unauthorized`. Logout revokes the family only when the token belongs to
  the caller.
- **Passwords**: argon2id with m=19456 KiB, t=2, p=1, a 16-byte salt and a 32-byte hash, compared in
  constant time. An unknown email gets a dummy-hash comparison, and both failures return the same
  `invalid-credentials`. Password length is 12-128 (schema).
- **Tenant isolation and roles**: every org-scoped use case starts with `TenantAccess.member` (`404`
  for a non-member). Every lookup is scoped by `orgId` (`findByIdAndOrgId`, `lockByIdAndOrgId`,
  `bookings.owner(id, orgId)`, deliveries by `webhookId` after the subscription is scoped). Drafts
  are `404` for members, and other members' bookings are `404` for members. Role checks match the
  spec §3.1 matrix in Org, Member, Venue, Event, Booking, Webhook, Calendar and Audit. No use case was
  found that skips `TenantAccess`. An event's venue must belong to the same org. Unauthenticated
  `calendar.ics` checks the HMAC, then that the token belongs to the org in the path, then that it is
  not revoked.
- **Mass assignment**: all 13 request schemas use `additionalProperties: false`. Duplicate JSON keys
  and trailing tokens are rejected (`Payload.STRICT`).
- **Error precedence and routing**: the route table matches the raw URI. Unknown or encoded paths
  answer `404` before any handler, a known path with an undeclared method answers `405` with `Allow`,
  and `/__test__/*` is `404` outside test mode.
- **Test mode**: starting with test mode refuses a non-loopback `server.address` (`AforoRuntime`).
  The default bind is `127.0.0.1`.
- **Body limit**: `Content-Length` is checked, then the body is read with a bound of 64 KiB + 1 (this
  also covers chunked bodies), and anything larger answers `413`.
- **Rate limits and client IP**: the policies and quotas match spec §3.5. `X-Forwarded-For` is used
  only when the TCP peer is in the exact-IP `AFORO_TRUSTED_PROXIES` list, taking the right-most hop
  that is not a trusted proxy. No `forward-headers-strategy` is set. Expired windows are evicted.
- **Webhooks**: outside test mode only `https` is accepted, URLs with userinfo are refused, every
  resolved address must be global (loopback, RFC 1918, link-local, CGNAT, 0/8, 192.0.0/24, TEST-NETs,
  198.18/15, 240/4, multicast, ULA, 2001:db8, mapped IPv4, and only 2000::/3 allowed). The check runs
  at creation (`422`) and before every attempt, and redirects are never followed. The HMAC-SHA256
  signature is `t.<body>` with the real-clock `t`. Secrets are `whsec_` + 32 random bytes, encrypted
  with AES-256-GCM (random 96-bit IV, 128-bit tag), shown once, and never returned by GET.
- **Calendar tokens**: HMAC-SHA256 (truncated to 192 bits) over `cal|tokenId|orgId`, with a
  canonical-encoding check, constant-time comparison, a revocation lookup, and `404` for every
  failure. iCal text is escaped (RFC 5545) and lines are folded.
- **CSV injection**: cells starting with `= + - @ TAB CR` get a `'` prefix and are quoted per RFC 4180.
- **SQL**: every query is JPQL or JDBC with bound parameters. `LIKE` input is escaped, and only
  constant schema names are concatenated.
- **Errors**: unexpected exceptions return a generic `500` problem. Stack traces go only to the
  server log. Problem bodies carry the path without the query string. Whitelabel is disabled and
  actuator endpoints are off (`access.default: none`, no exposure).
- **Logging**: no token, password, refresh token or secret is logged. `KeyMaterial.toString()` is
  redacted.
- **CORS**: not enabled (no CORS mapping or `@CrossOrigin`), as spec §3.7 says.
- **Secrets in the repo**: none (gitleaks). `.env` and `*.pem` are git-ignored, and so are `reports/`
  and `.aforo-spec/`.

## Verdict

**No blockers. Conditional pass for publication.** Making the repository public is acceptable once
the owner decides on F-07 (the commit address and local paths). The authentication, tenant isolation,
role matrix, mass-assignment, test-mode and token controls match the spec and the threat model.

Fix F-01 (one slow receiver stalls the dispatcher for every tenant) before any deployment with
webhooks open to untrusted tenants. F-02 to F-06 are minor hardening items for the next work unit.
The advisories are backlog items or already accepted in the spec.
