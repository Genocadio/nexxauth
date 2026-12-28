package com.nexxserve.nexxauth.dto.response;

/**
 * A console sign-in waiting for a code sent to {@code maskedEmail}: to prove
 * the email, or as the account's two-step sign-in. Send it with
 * {@code ticket} to finish.
 */
public record EmailVerificationPending(
        String ticket,
        String maskedEmail,
        long expiresInSeconds,
        long resendInSeconds,
        /** Why the code was sent: to prove a new email, or as the account's two-step sign-in. */
        Reason reason
) {
    public enum Reason { VERIFY_EMAIL, SIGN_IN_CODE }
}
