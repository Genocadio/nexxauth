-- New organisations get email verification (optional: users are asked to
-- verify, not blocked) and the breached-password check switched on by default.
-- Existing organisations keep exactly the settings they have today.

-- Organisations that never had their config row created would otherwise pick
-- up the new defaults the first time it is lazily created; pin them to the old
-- defaults first.
INSERT INTO organisation_auth_configs (organisation_id, created_at, updated_at)
SELECT o.id, now(), now()
FROM organisations o
WHERE NOT EXISTS (SELECT 1 FROM organisation_auth_configs c WHERE c.organisation_id = o.id);

ALTER TABLE organisation_auth_configs ALTER COLUMN email_verification_enabled SET DEFAULT TRUE;
ALTER TABLE organisation_auth_configs ALTER COLUMN password_breached_check_enabled SET DEFAULT TRUE;
