-- A console account can ask for an emailed code at every sign-in, on top of
-- its password.
ALTER TABLE platform_users ADD COLUMN two_factor_enabled BOOLEAN NOT NULL DEFAULT FALSE;
