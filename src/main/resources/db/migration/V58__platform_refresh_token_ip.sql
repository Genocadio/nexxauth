-- The IP a console session was last used from (sign-in or last refresh), so a
-- refresh from elsewhere can be logged.
ALTER TABLE refresh_tokens ADD COLUMN ip_address VARCHAR(45);
