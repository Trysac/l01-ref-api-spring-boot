# ADR-0005: Servlet filters instead of Spring Security for the contract's error precedence

- Status: accepted
- Date: 2026-11-21
- Tags: revisable-por-miguel

## Context and problem statement
The sheet suggests Spring Security with `oauth2-resource-server`. The contract fixes the order
of answers (spec §3.1): `405` for an undeclared method on a known path, then `401`, `404`
(tenant isolation), `403`, `400`, `422`, `428/412`, `409`. Spring Security's filter chain
answers `401` before routing knows whether the path or method exists.

## Decision
Three ordered servlet filters built from the contract's route table:
1. `CorrelationFilter`: `X-Request-Id`, `traceparent` → `traceId`, language, `nosniff`.
2. `RoutingFilter`: `404` unknown path, `405` with the complete `Allow`, `/__test__/*` hidden
   without test mode, `413` above 64 KiB.
3. `AuthFilter`: `401` with `WWW-Authenticate: Bearer`, then the rate-limit policies
   (`user`, `login`, `register`, `refresh`) with `429` and `Retry-After`. Since app 1.1.0
   (contract 2.0.0, RN-15) `addMember` also counts against `invite` (20 per 600 s per user)
   right after `user`, so every request counts whatever its outcome, and both policies are
   listed in `RateLimit-Policy` and `RateLimit`. Each window keeps its own length, also when
   the sweep drops expired windows.
JWT ES256 validation uses Nimbus directly with the business clock and rejects any other
`alg`, unknown `kid` and `jwk`/`jku`/`x5u`/`x5c`/`crit` headers. Each use case then checks, in
order: membership (`404`), visibility (`404`), role (`403`), parameters (`400`), body schema
(`400`/`422`), merged-field rules (`422`), `If-Match` (`428`/`412`), business rules under the
row lock (`409`).

## Consequences
- Good: the precedence is exact and visible in one place per layer; 135/135 security cases.
- Bad: no `@PreAuthorize`; authorization lives in `TenantAccess` and the use cases, so new
  operations must call it (covered by the role and tenant matrices of the suite).
