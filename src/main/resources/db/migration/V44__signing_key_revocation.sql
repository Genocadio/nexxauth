-- Immediate revocation of a compromised organisation signing key: tokens
-- signed with a revoked key stop verifying at once (rotation alone keeps the
-- retired key valid until its tokens expire), and the key leaves the public
-- key list so downstream verifiers drop it too.
ALTER TABLE organisation_signing_keys ADD COLUMN revoked_at TIMESTAMP WITH TIME ZONE NULL;
