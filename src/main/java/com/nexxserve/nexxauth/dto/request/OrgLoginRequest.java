package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.SignInMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Starts an organisation sign-in. The organisation is the one of the
 * {@code X-Client-Id} client. A code this sends, and any second step, is
 * finished at {@code POST /auth/login/code}.
 *
 * @param identifier     username, email, phone or a login field
 * @param identifierType what {@code identifier} is; when omitted each enabled kind is tried
 * @param authType       {@code PASSWORD} (send {@code password}) or {@code CODE} (a code is sent to the
 *                       email or phone in {@code identifier}). When omitted: {@code PASSWORD} if a
 *                       password is sent, otherwise the organisation's default
 * @param organisationId <b>internal only</b>: the console's own portal, which has no client. External
 *                       clients never send it; the client header wins when both are present
 * @param captchaToken   when the client requires CAPTCHA
 */
public record OrgLoginRequest(
        @NotBlank(message = "Identifier is required")
        @Size(max = 255, message = "Identifier must be at most 255 characters")
        String identifier,

        @Nullable OrgIdentifierType identifierType,

        @Nullable SignInMethod authType,

        @Size(max = 72, message = "Password must be at most 72 characters")
        @Nullable String password,

        @Nullable Long organisationId,

        @Size(max = 5000, message = "Captcha token too large")
        @Nullable String captchaToken
) {
}
