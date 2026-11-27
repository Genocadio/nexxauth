-- Default password minimum length for organisations is 6 characters (unless customized).
ALTER TABLE organisation_auth_configs ALTER COLUMN password_min_length SET DEFAULT 6;
