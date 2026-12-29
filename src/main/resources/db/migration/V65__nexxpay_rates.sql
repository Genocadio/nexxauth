-- NexxPay rates, in basis points (1 bp = 0.01 %, so 2.5 % = 250).
--   provider_rate_bps: what the provider charges NexxPay (e.g. MTN 2.5 %).
--   default_rate_bps:  what a platform pays unless the owner sets its own rate.
ALTER TABLE nexxpay_provider_accounts ADD COLUMN provider_rate_bps INTEGER NOT NULL DEFAULT 0;
ALTER TABLE nexxpay_provider_accounts ADD COLUMN default_rate_bps INTEGER NOT NULL DEFAULT 0;

-- A platform's own rate for a method, set only by the system owner; NULL: the default.
ALTER TABLE platform_payment_methods ADD COLUMN rate_bps INTEGER;

-- What each payment was charged, fixed when it was created (later rate changes
-- never rewrite it). NULL on payments made before rates existed, and on BYOK
-- payments (the money lands in the tenant's own account).
ALTER TABLE payments ADD COLUMN provider VARCHAR(40);
ALTER TABLE payments ADD COLUMN fee_rate_bps INTEGER;
ALTER TABLE payments ADD COLUMN provider_rate_bps INTEGER;
ALTER TABLE payments ADD COLUMN fee_minor BIGINT;
ALTER TABLE payments ADD COLUMN provider_fee_minor BIGINT;
ALTER TABLE payments ADD COLUMN net_minor BIGINT;

CREATE INDEX idx_payments_created ON payments (created_at);
