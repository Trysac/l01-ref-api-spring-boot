-- Contract 1.1.0 (2026-11-21). Same as ../postgresql/V4__spec_1_1.sql.
-- #18: the Content-Language of a recorded problem, so a replay returns it with its body.
alter table idempotency_records add column response_language varchar(8);
-- #17: last_attempt_at and next_attempt_at are wire times on the business clock; due_at is the
-- real-clock instant the dispatcher schedules on.
alter table webhook_deliveries add column due_at timestamp with time zone;
update webhook_deliveries set due_at = next_attempt_at;
drop index webhook_deliveries_due_idx;
create index webhook_deliveries_due_idx on webhook_deliveries (status, due_at, seq);
