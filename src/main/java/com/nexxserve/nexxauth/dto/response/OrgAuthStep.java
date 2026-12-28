package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Something an organisation user should do, with how strongly and how. Listed
 * most pressing first in every {@link OrgAuthResponse} and by
 * {@code GET /users/me/steps}.
 *
 * @param action      what to do
 * @param level       {@code REQUIRED}: no session until it is done (the
 *                    response is {@code ACTION_REQUIRED}); {@code REQUIRED_SOON}:
 *                    becomes required at {@code deadline}; {@code RECOMMENDED}:
 *                    a suggestion the user may dismiss
 * @param reason      why it is asked
 * @param deadline    for {@code REQUIRED_SOON}, when it starts blocking sign-in
 * @param target      the address it concerns, when there is one
 * @param codeSent    a code is already on its way to {@code target}: ask for it
 *                    and send it to {@code start}
 * @param start       the endpoint that does (or starts) it; send the action
 *                    token while {@code ACTION_REQUIRED}, else the access token.
 *                    A sent sign-in code goes back to {@code /auth/login} as
 *                    {@code {"verificationCode": "..."}}
 * @param dismissible whether {@code POST /users/me/steps/{action}/dismiss} may hide it
 */
public record OrgAuthStep(
        OrgUserAction action,
        Level level,
        Reason reason,
        @Nullable Instant deadline,
        @Nullable Target target,
        boolean codeSent,
        Endpoint start,
        boolean dismissible
) {

    public enum Level { REQUIRED, REQUIRED_SOON, RECOMMENDED }

    /** The {@code actions} names of {@code steps}: only those older clients know, each once. */
    public static java.util.List<OrgUserAction> listed(java.util.List<OrgAuthStep> steps) {
        return steps.stream().map(OrgAuthStep::action).filter(OrgUserAction.LISTED::contains).distinct().toList();
    }

    public enum Reason {
        /** A sign-in code (2FA or code sign-in) was sent. */
        SIGN_IN_CODE,
        /** The password is temporary or was reset by an administrator. */
        TEMPORARY_PASSWORD,
        /** The organisation has profile fields every user must fill in. */
        REQUIRED_PROFILE_FIELDS,
        /** The organisation requires this address to be verified. */
        VERIFICATION_REQUIRED,
        /** The organisation verifies addresses, without requiring it. */
        VERIFICATION_RECOMMENDED,
        /** Lets the user recover the account or get codes. */
        ACCOUNT_RECOVERY,
        /** Opens a sign-in method the organisation offers. */
        NEW_SIGN_IN_METHOD
    }

    /** The address a step concerns: its channel, id (for the {@code /users/me}
     * address endpoints) and a masked form to show. */
    public record Target(VerificationChannel channel, @Nullable Long addressId, @Nullable String masked) {
    }

    /** An endpoint, as {@code method} and absolute {@code path}. */
    public record Endpoint(String method, String path) {
    }
}
