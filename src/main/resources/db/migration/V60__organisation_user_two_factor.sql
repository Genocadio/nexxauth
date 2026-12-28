-- A user's own choice to confirm every password sign-in with an emailed or
-- texted code, whatever the organisation-wide two-factor setting.
ALTER TABLE organisation_users ADD COLUMN two_factor_enabled BOOLEAN NOT NULL DEFAULT FALSE;
