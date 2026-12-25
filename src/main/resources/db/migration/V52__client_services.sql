-- Which organisation APIs each client may call with its token (see
-- ClientService). Existing SERVER clients keep everything they could do;
-- web and app clients hold none: a token shipped in an app is public.
ALTER TABLE organisation_clients ADD COLUMN services VARCHAR(200) NOT NULL DEFAULT '';
UPDATE organisation_clients SET services = 'USERS,PAYMENTS,NOTIFICATIONS,WEBHOOKS' WHERE client_type = 'SERVER';
