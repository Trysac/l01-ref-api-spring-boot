-- Review fixes (2026-11-21). Same as ../postgresql/V3__review_fixes.sql; H2 has no partial
-- index (plain composite instead) and the payload columns are recreated as varchar (the
-- tables are empty when this runs: local-lite H2 is in memory).
alter table idempotency_records add column lease_until timestamp with time zone;
alter table outbox drop column payload;
alter table outbox add column payload varchar not null;
alter table webhook_deliveries drop column payload;
alter table webhook_deliveries add column payload varchar not null;
alter table webhook_deliveries add column trace_id varchar(32);
create index webhook_deliveries_pending_idx on webhook_deliveries (webhook_id, resource_id, status, seq);
