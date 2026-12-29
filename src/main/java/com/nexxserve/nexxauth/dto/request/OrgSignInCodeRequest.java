package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * A code sent during sign-in (a passwordless code, a two-step code, or the
 * code that verifies an address at sign-in), with the response's
 * {@code actionToken} as {@code Authorization: Bearer}.
 */
public record OrgSignInCodeRequest(
        @NotBlank @Size(max = 100) String code,
        /** When the client requires a CAPTCHA. */
        @Nullable @Size(max = 5000) String captchaToken
) {
}
