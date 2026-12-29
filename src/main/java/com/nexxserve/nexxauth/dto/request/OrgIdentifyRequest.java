package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Who is signing in, before they choose how: the identifier they typed.
 * {@code identifierType} is optional (by shape: {@code @} is an email, a
 * leading {@code +} or digits a phone, anything else a username).
 */
public record OrgIdentifyRequest(
        @NotBlank @Size(max = 255) String identifier,
        @Nullable OrgIdentifierType identifierType,
        /** When the client requires a CAPTCHA. */
        @Nullable @Size(max = 5000) String captchaToken
) {
}
