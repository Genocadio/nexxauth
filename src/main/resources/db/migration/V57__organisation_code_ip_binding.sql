-- Per-organisation choice of how a requested code is tied to the requesting
-- IP (EXACT, NETWORK, OFF); null follows the server's setting.
ALTER TABLE organisation_auth_configs ADD COLUMN code_ip_binding VARCHAR(10);
