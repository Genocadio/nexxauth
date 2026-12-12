-- Per-role auth method / MFA policy.
ALTER TABLE organisation_roles ADD COLUMN allowed_auth_methods VARCHAR(200);
ALTER TABLE organisation_roles ADD COLUMN require_mfa BOOLEAN NOT NULL DEFAULT FALSE;
