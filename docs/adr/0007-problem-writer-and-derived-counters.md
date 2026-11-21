# ADR-0007: Own problem writer instead of ProblemDetail; seat counters derived under the lock

- Status: accepted
- Date: 2026-11-21
- Tags: revisable-por-miguel

## Context and problem statement
The sheet asks for errors "con `ProblemDetail` nativo de Spring mapeado al catálogo" and an
`events.seats_taken` column. Two contract details pull the other way: idempotent replays must
return byte-equivalent problem bodies (RN-05), and the response body must be identical across
Spring's Jackson 3 web stack and the Jackson 2 schema validator. For counters, every booking
decision already holds the event row lock (ADR-0001).

## Decision
- **Problems**: `ProblemWriter` renders RFC 9457 bodies from `problems.yaml` (type, code,
  localized title, `Content-Language`, instance, traceId, errors) as bytes with one Jackson 2
  mapper. Spring's `ProblemDetail` is not used, because its serialization could differ between
  the original answer and the stored replay.
- **Counters**: `seatsTaken` and `waitlistTaken` are recomputed with an aggregate query after
  the `FOR UPDATE` lock, instead of a stored `seats_taken` column. There is a single source of
  truth (the bookings) and no counter can drift.

## Consequences
- Good: byte-identical replays; no denormalized counter to repair.
- Contract 1.1.0 (r1-aforo-spec #18): a replay is identical in its headers too. The
  `Content-Language` of a recorded `409` is stored with the body
  (`idempotency_records.response_language`, migration V4) and returned by the replay, whatever
  the language of the repeated request. Version 1.0.0 took it from the current request, so a
  replay could say `en` over a Spanish body. `Accept-Language` is now ranked by `q` (RFC 9110
  §12.5.4: highest `q` among `es`/`en`, equal `q` keeps header order, `q=0` excludes, default
  `en`) instead of taking the first supported tag in header order.
- Bad: the aggregate runs while the hot row is locked; lock hold time must be measured on
  PostgreSQL during the 300-client race (Docker phase D6). If it is too long, add the column
  maintained in the same transaction.
