package com.nexxserve.nexxauth.dto.response;

/**
 * What the console's sign-in pages offer. Both are on exactly when
 * NexxNotify's shared setup can send email.
 */
public record PlatformAuthOptionsResponse(
        boolean emailVerification,
        boolean passwordReset
) {
}
