-- Dispatcher state of webhook deliveries (part B).
-- auto_attempts: automatic attempts (at most 7, spec 3.6); attempts also counts redeliveries.
-- locked_until: lease of the attempt in flight; redeliver_requested: a manual attempt queued,
-- kept even while an attempt is in flight so a redelivery is never lost.
alter table webhook_deliveries add column auto_attempts integer default 0 not null;
alter table webhook_deliveries add column locked_until timestamp with time zone;
alter table webhook_deliveries add column redeliver_requested boolean default false not null;
