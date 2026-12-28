package com.nexxserve.nexxauth.entity;

/**
 * Pending actions returned to an organisation user on login/refresh so the
 * client can guide the user. A gating action restricts the session: the user
 * gets a short-lived access token (fixed 5 minutes), no refresh token, and only
 * the action endpoints are reachable until it is completed. Which actions gate
 * is decided per user by {@code OrgUserActions.hasPendingGatingAction}: always
 * CHANGE_PASSWORD, and VERIFY_EMAIL / VERIFY_PHONE when the verification is
 * mandatory for that user. Others (e.g. {@link #UPDATE_PROFILE}) are advisory.
 */
public enum OrgUserAction {

    /** An OTP code is needed to complete authentication (e.g. passwordless sign-in, 2FA, or login challenge). */
    OTP_NEEDED,

    /** The password is temporary (or a forced change was triggered) and the
     * user must set a new one before anything else. */
    CHANGE_PASSWORD,

    /** One or more required organisation user fields have no value for this
     * user; the profile must be completed. */
    UPDATE_PROFILE,

    /** The organisation requires email verification and the user's email is
     * not verified yet. Advisory unless mandatory for the user (see above). */
    VERIFY_EMAIL,

    /** The organisation requires phone verification and the user's phone is
     * not verified yet. Advisory unless mandatory for the user (see above). */
    VERIFY_PHONE,

    /** Recommended: add an email address (account recovery, sign-in by code).
     * Only in a response's {@code steps}, never in {@code actions} or the token. */
    ADD_EMAIL,

    /** Recommended: add a phone number (sign-in by SMS code, recovery).
     * Only in a response's {@code steps}, never in {@code actions} or the token. */
    ADD_PHONE;

    /** The actions listed in {@code actions} and the access token's claim; the
     * newer ones appear only as {@code steps}, so clients that know only these
     * keep working. */
    public static final java.util.Set<OrgUserAction> LISTED =
            java.util.EnumSet.of(OTP_NEEDED, CHANGE_PASSWORD, UPDATE_PROFILE, VERIFY_EMAIL, VERIFY_PHONE);
}
