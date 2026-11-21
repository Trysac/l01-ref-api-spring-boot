# ADR-0001: Pessimistic row lock on the event (SELECT … FOR UPDATE) over optimistic locking

- Status: accepted
- Date: 2026-11-20
- Deciders: principal engineer (agent), sheet L01 §1

## Context and problem statement
RN-04: with 300 simultaneous single-seat requests on a 50-seat event, exactly 50 are
confirmed and 25 waitlisted. Every booking reads the event's counters, decides
(confirmed / waitlisted / full) and writes; cancellations promote the waitlist in the same
transaction (RN-06). Each R1 implementation uses a different strategy so readers can compare.

## Considered options
1. Pessimistic: `SELECT … FOR UPDATE` on the event row, then decide and write.
2. Optimistic: `@Version` on the event, retry on `OptimisticLockException`.
3. Atomic conditional `UPDATE … SET seats_taken = seats_taken + :n WHERE seats_taken + :n <= capacity`.

## Decision
Option 1 (the sheet assigns it to L01). The booking and cancellation use cases lock the event
row first (`@Lock(PESSIMISTIC_WRITE)` → `FOR UPDATE` on PostgreSQL and H2), so every
decision about that event is serialized while other events proceed in parallel. FIFO
promotion runs inside the same transaction and lock. RN-02 is enforced twice: under the lock
in code, and by the partial unique index on PostgreSQL.

## Consequences
- Good: the invariant holds by construction; no retry loops; easy to reason about.
- Bad: one hot event serializes its bookings (throughput bounded by one row), and the lock is
  held during the transaction, so it must stay short (no remote calls: webhooks go through the
  outbox). Under 300 virtual threads the bottleneck is the connection pool (Hikari 20).
- The `version` column feeds ETags and `If-Match`; it is not used for optimistic locking.
- The same strategy covers the invitations of contract 2.0.0 (RN-15): `addMember` locks the
  organization row, so concurrent invites of one email share one pending invitation;
  accepting and revoking lock the invitation row, so concurrent accepts create one
  membership and concurrent revokes write one audit entry (like the calendar-token revoke).

## Validation
The race layer of the conformance suite (RACE-01..05) and an in-repo race test with 500
virtual threads.
