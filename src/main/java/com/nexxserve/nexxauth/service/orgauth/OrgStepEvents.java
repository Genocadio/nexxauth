package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Tells the organisation's webhook receiver when a required step is put on a
 * user, done, or taken away, so apps need not wait for the user's next
 * sign-in. Callers take a {@link #before} snapshot, change the user, then call
 * {@link #after}: only the three required steps an account can carry are
 * followed (a temporary password, a demanded email or phone verification).
 */
@Component
public class OrgStepEvents {

    public static final String REQUIRED = "USER_STEP_REQUIRED";
    public static final String COMPLETED = "USER_STEP_COMPLETED";
    public static final String REMOVED = "USER_STEP_REMOVED";
    /** Many users at once: one event with a count. */
    public static final String REQUIRED_FOR_USERS = "USERS_STEP_REQUIRED";
    public static final String REMOVED_FOR_USERS = "USERS_STEP_REMOVED";

    private final WebhookOutbox outbox;

    public OrgStepEvents(WebhookOutbox outbox) {
        this.outbox = outbox;
    }

    /** The user's required steps before a change. */
    public record Snapshot(boolean temporaryPassword, boolean email, boolean phone) {
    }

    public static Snapshot before(OrganisationUser user) {
        return new Snapshot(user.isTemporaryPassword(), user.isRequireEmailVerificationAtNextLogin(),
                user.isRequirePhoneVerificationAtNextLogin());
    }

    /** Sends an event for each required step that appeared or went away since {@code before}. */
    public void after(OrganisationUser user, Snapshot before) {
        changed(user, OrgUserAction.CHANGE_PASSWORD, before.temporaryPassword(), user.isTemporaryPassword(),
                null, false);
        changed(user, OrgUserAction.VERIFY_EMAIL, before.email(), user.isRequireEmailVerificationAtNextLogin(),
                user.getEmailVerificationDueAt(), user.isEmailVerified());
        changed(user, OrgUserAction.VERIFY_PHONE, before.phone(), user.isRequirePhoneVerificationAtNextLogin(),
                user.getPhoneVerificationDueAt(), user.isPhoneVerified());
    }

    /** A verification demanded of (or lifted from) {@code users} accounts in one go. */
    public void forUsers(com.nexxserve.nexxauth.entity.Organisation organisation, String event, OrgUserAction action,
                         @Nullable Instant deadline, int users) {
        boolean required = REQUIRED_FOR_USERS.equals(event);
        outbox.bulkStepEvent(organisation, event, action.name(), required ? level(deadline).name() : null,
                required ? deadline : null, users);
    }

    private void changed(OrganisationUser user, OrgUserAction action, boolean was, boolean now,
                         @Nullable Instant deadline, boolean done) {
        if (was == now) {
            return;
        }
        if (now) {
            OrgAuthStep.Level level = level(deadline);
            outbox.stepEvent(user, REQUIRED, action.name(), level.name(),
                    level == OrgAuthStep.Level.REQUIRED_SOON ? deadline : null);
        } else {
            // A temporary password is only ever cleared by choosing a new one.
            boolean completed = action == OrgUserAction.CHANGE_PASSWORD || done;
            outbox.stepEvent(user, completed ? COMPLETED : REMOVED, action.name(), null, null);
        }
    }

    private static OrgAuthStep.Level level(@Nullable Instant deadline) {
        return deadline != null && Instant.now().isBefore(deadline)
                ? OrgAuthStep.Level.REQUIRED_SOON : OrgAuthStep.Level.REQUIRED;
    }
}
