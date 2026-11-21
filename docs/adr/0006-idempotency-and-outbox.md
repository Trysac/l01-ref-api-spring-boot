# ADR-0006: Two-step idempotency claim and an outbox with ordered dispatch

- Status: accepted
- Date: 2026-11-21

## Context and problem statement
RN-05 requires one booking per (user, key) under concurrency, a byte-equivalent replay of the
recorded `201`/`409`, and `422` on a different body. §3.6 requires webhooks written in the
same transaction as the change, delivered in commit order per subscription and resource,
with retries, redelivery and SSRF checks.

## Decision
- **Idempotency**: the key is claimed by inserting `(user, key, hash, in_progress)` in its own
  committed transaction (`REQUIRES_NEW`); the primary key makes concurrent duplicates wait and
  then answer the replay, `409 idempotency-in-progress` or `422 idempotency-mismatch`. A `201`
  is recorded in the booking transaction; a `409` is rendered by the web layer (exact problem
  bytes and original `traceId`) and recorded right after; any other outcome releases the key.
  The hash is SHA-256 of the canonical JSON body (spec RN-05; see r1-aforo-spec#13).
- **Outbox**: every change writes an outbox row and one pending delivery per matching
  subscription in the same transaction, so the delivery log is visible at commit.
- **Dispatcher**: `@Scheduled` every 250 ms; claims with `FOR UPDATE SKIP LOCKED` on
  PostgreSQL (plain `FOR UPDATE` on H2, single process); a 60 s lease; a delivery is skipped
  while an older pending sibling exists for the same subscription and resource (strict order,
  r1-aforo-spec#14); HTTP/1.1, 10 s timeout, no redirects, at most 4 parallel attempts;
  retries 1, 2, 4, 8, 16, 32 min, scheduled on the real clock (`due_at`) while the wire
  `lastAttemptAt`/`nextAttemptAt` use the business clock (spec §3.8, 1.1.0 #17); redeliver sets a flag served after an in-flight
  attempt; manual attempts do not use the automatic budget.
- **SSRF** outside test mode: `https` only and every resolved address global (loopback,
  RFC 1918, link-local, CGNAT, reserved, documentation, multicast, ULA, mapped IPv4 rejected),
  at creation (`422`) and before every attempt.

## Consequences
- Good: exactly-once booking per key on H2 and PostgreSQL; no lost or reordered deliveries.
- Bad: one failing delivery blocks later ones for the same resource until it succeeds or is
  `failed`; DNS is resolved then connected, so a narrow rebinding window remains (pinning the
  resolved address would close it, roadmap).
