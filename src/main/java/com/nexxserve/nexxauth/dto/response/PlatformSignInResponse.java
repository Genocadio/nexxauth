package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

/**
 * The answer to a console sign-in or sign-up: the session's fields, as in
 * {@link AuthResponse}, or, for an account that has not proved its email
 * while email can be sent, only {@code emailVerification} to finish first
 * ({@code POST /auth/email-verification/verify} then answers with the session).
 */
public record PlatformSignInResponse(
        @Nullable String accessToken,
        @Nullable String refreshToken,
        @Nullable String tokenType,
        long expiresInSeconds,
        @Nullable PlatformUserResponse user,
        @Nullable EmailVerificationPending emailVerification
) {
    public static PlatformSignInResponse signedIn(AuthResponse session) {
        return new PlatformSignInResponse(session.accessToken(), session.refreshToken(), session.tokenType(),
                session.expiresInSeconds(), session.user(), null);
    }

    public static PlatformSignInResponse verifyEmail(EmailVerificationPending pending) {
        return new PlatformSignInResponse(null, null, null, 0, null, pending);
    }
}
