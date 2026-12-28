-- Console (platform) accounts prove their email with a code, and reset a
-- forgotten password with one, whenever NexxNotify can send email. Existing
-- accounts start unverified: their next sign-in asks for a code.
ALTER TABLE platform_users ADD COLUMN email_verified_at TIMESTAMP WITH TIME ZONE;

-- One live code per account and purpose: a new one replaces the last. Codes
-- and sign-in tickets are stored only as hashes.
CREATE TABLE platform_user_codes (
    id               BIGINT PRIMARY KEY,
    platform_user_id BIGINT       NOT NULL REFERENCES platform_users (id) ON DELETE CASCADE,
    purpose          VARCHAR(30)  NOT NULL CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    code_hash        VARCHAR(100) NOT NULL,
    ticket_hash      VARCHAR(100),
    attempts         INT          NOT NULL DEFAULT 0,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_platform_user_codes_user_purpose UNIQUE (platform_user_id, purpose)
);
CREATE UNIQUE INDEX uq_platform_user_codes_ticket ON platform_user_codes (ticket_hash);
