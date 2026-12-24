package com.nexxserve.nexxauth.util;

/** Reads the token of an {@code Authorization: Bearer ...} header. */
public final class BearerTokens {

    private BearerTokens() {
    }

    /** The trimmed token, or null when the header is absent or not a Bearer header
     * (the scheme is matched case-insensitively, as HTTP requires). */
    public static String of(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = authorizationHeader.substring(7).trim();
        return token.isEmpty() ? null : token;
    }
}
