-- Pre-registration takeover guard. True while the account's password was set
-- by someone who has not yet proven control of the account's email/phone (e.g.
-- self-registration with an unverified address). Signing in with a code sent
-- to that address while the flag is set revokes every session and removes the
-- password, so whoever registered someone else's address cannot keep a way in.
-- Existing accounts start unflagged.
ALTER TABLE organisation_users ADD COLUMN password_unconfirmed BOOLEAN NOT NULL DEFAULT FALSE;
