package com.nexxserve.nexxauth.dto.response;

/**
 * A sign-in waiting for a code from the account's authenticator app (or a
 * recovery code): send it with {@code ticket} to {@code POST /auth/authenticator/verify}.
 */
public record AuthenticatorChallenge(String ticket, long expiresInSeconds) {
}
