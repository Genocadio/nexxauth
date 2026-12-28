-- A code a client asked for is bound to that request: the IP it came from,
-- and the hash of a nonce carried only in the verification token returned
-- with it. Both stay null for codes nobody asked for on the user's behalf
-- (admin sends, sign-up sends, magic links), which work as before.
ALTER TABLE organisation_verification_tokens ADD COLUMN request_ip VARCHAR(45);
ALTER TABLE organisation_verification_tokens ADD COLUMN binding_hash VARCHAR(64);
