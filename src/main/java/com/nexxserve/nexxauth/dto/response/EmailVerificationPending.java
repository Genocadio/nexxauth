package com.nexxserve.nexxauth.dto.response;

/**
 * A console sign-in waiting for the account to prove its email: a code was
 * sent to {@code maskedEmail}; send it with {@code ticket} to finish.
 */
public record EmailVerificationPending(
        String ticket,
        String maskedEmail,
        long expiresInSeconds,
        long resendInSeconds
) {
}
