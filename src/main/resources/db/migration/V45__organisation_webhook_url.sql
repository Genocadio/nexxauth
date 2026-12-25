-- Per-organisation receiver of signed lifecycle webhooks. NULL = the
-- deployment-wide app.auth-webhooks.url (CAVGO_AUTH_WEBHOOK_URL), so existing
-- organisations keep their current delivery.
ALTER TABLE organisations ADD COLUMN webhook_url VARCHAR(500) NULL;
