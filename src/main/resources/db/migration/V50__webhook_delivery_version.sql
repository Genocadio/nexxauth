-- Optimistic locking for webhook deliveries: a dispatcher that outlived its
-- lock, or a redelivery, can no longer overwrite a newer state.
ALTER TABLE webhook_deliveries ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
