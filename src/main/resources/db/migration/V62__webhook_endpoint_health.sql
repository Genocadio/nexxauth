-- An endpoint whose every delivery has failed since failing_since is turned
-- off after a while (app.webhooks.disable-after-failing, 3 days by default);
-- disabled_reason says so until someone turns it back on.
ALTER TABLE webhook_endpoints ADD COLUMN failing_since TIMESTAMP WITH TIME ZONE NULL;
ALTER TABLE webhook_endpoints ADD COLUMN disabled_reason VARCHAR(200) NULL;
