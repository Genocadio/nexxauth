-- Per-account sign-in lockout, previously an in-memory cache on each instance:
-- lost on every restart and not shared between instances, so an attacker got a
-- fresh budget per instance. One row per lock key (an organisation identifier,
-- canonicalised, or an organisation user id).
CREATE TABLE account_lockouts (
    lock_key           VARCHAR(400) PRIMARY KEY,
    failure_count      INT NOT NULL,
    window_started_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until       TIMESTAMP WITH TIME ZONE,
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_account_lockouts_updated ON account_lockouts (updated_at);
