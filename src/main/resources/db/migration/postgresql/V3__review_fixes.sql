-- Review fixes (2026-11-21).
-- M1: processing lease of an in-progress idempotency claim (real clock); a stale claim is taken over.
alter table idempotency_records add column lease_until timestamp with time zone;
-- m1: signed and replayed payloads are stored as text, byte for byte (jsonb would reorder keys).
alter table outbox alter column payload type text using payload::text;
alter table webhook_deliveries alter column payload type text using payload::text;
-- F1: trace of the change that produced a delivery, propagated as traceparent on every attempt.
alter table webhook_deliveries add column trace_id varchar(32);
-- m8: the dispatcher's older-pending-sibling check.
create index webhook_deliveries_pending_idx on webhook_deliveries (webhook_id, resource_id, seq)
    where status = 'pending';
