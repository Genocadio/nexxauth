package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Asks for a new email verification code for a console sign-in. */
public record EmailVerificationResendRequest(
        @NotBlank(message = "Ticket is required")
        @Size(max = 100, message = "Ticket is too long")
        String ticket
) {
}
