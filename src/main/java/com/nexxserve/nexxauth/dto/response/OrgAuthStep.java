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
 * @param message     a sentence to show the user, saying what to do (English)
 */
public record OrgAuthStep(
        OrgUserAction action,
        Level level,
        Reason reason,
        @Nullable Instant deadline,
        @Nullable Target target,
        boolean codeSent,
        Endpoint start,
        boolean dismissible,
        String message
) {

    /** A step whose {@code message} is written from its other parts. */
    public OrgAuthStep(OrgUserAction action, Level level, Reason reason, @Nullable Instant deadline,
                       @Nullable Target target, boolean codeSent, Endpoint start, boolean dismissible) {
        this(action, level, reason, deadline, target, codeSent, start, dismissible,
                messageOf(action, level, reason, deadline, target, codeSent));
    }

    /** True when the step stops a session: no tokens until it is done. */
    public boolean blocking() {
        return level == Level.REQUIRED;
    }

    static String messageOf(OrgUserAction action, Level level, Reason reason, @Nullable Instant deadline,
                            @Nullable Target target, boolean codeSent) {
        String address = target != null && target.masked() != null ? " " + target.masked() : "";
        String by = deadline != null
                ? " by " + java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")
                        .withZone(java.time.ZoneOffset.UTC).format(deadline)
                        + "; after that you will need to before you can sign in"
                : "";
        return switch (action) {
            case OTP_NEEDED -> "Enter the sign-in code we sent to" + (address.isEmpty() ? " you" : address) + ".";
            case CHANGE_PASSWORD -> "Your password is temporary. Choose a new one to continue.";
            case UPDATE_PROFILE -> "Complete your profile: some required details are missing.";
            case VERIFY_EMAIL, VERIFY_PHONE -> {
                String what = action == OrgUserAction.VERIFY_EMAIL ? "email address" : "phone number";
                if (codeSent) {
                    yield "Enter the code we sent to verify your " + what + address + ".";
                }
                yield switch (level) {
                    case REQUIRED -> "Verify your " + what + address + " to continue.";
                    case REQUIRED_SOON -> "Verify your " + what + address + by + ".";
                    case RECOMMENDED -> "Verify your " + what + address + " so you can use it to recover your account.";
                };
            }
            case ADD_EMAIL -> reason == Reason.NEW_SIGN_IN_METHOD
                    ? "Add an email address so you can sign in with a code."
                    : "Add an email address so you can recover your account.";
            case ADD_PHONE -> reason == Reason.NEW_SIGN_IN_METHOD
                    ? "Add a phone number so you can sign in with a text message code."
                    : "Add a phone number so you can recover your account.";
        };
    }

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
