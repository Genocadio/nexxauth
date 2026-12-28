-- "Verify at next login" can now come with a deadline: until then the step is
-- only announced (REQUIRED_SOON), from then on it blocks sign-in. NULL keeps
-- today's meaning: required now.
ALTER TABLE organisation_users ADD COLUMN email_verification_due_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE organisation_users ADD COLUMN phone_verification_due_at TIMESTAMP WITH TIME ZONE;

-- A recommended step the user chose to hide, until a time.
CREATE TABLE organisation_user_step_dismissals (
    id                   BIGINT PRIMARY KEY,
    organisation_user_id BIGINT      NOT NULL REFERENCES organisation_users (id) ON DELETE CASCADE,
    action               VARCHAR(30) NOT NULL,
    dismissed_until      TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_org_user_step_dismissals UNIQUE (organisation_user_id, action)
);
