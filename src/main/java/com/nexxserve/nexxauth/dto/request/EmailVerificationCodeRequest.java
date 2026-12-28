package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Finishes a console sign-in's email verification with the emailed code. */
public record EmailVerificationCodeRequest(
        @NotBlank(message = "Ticket is required")
        @Size(max = 100, message = "Ticket is too long")
        String ticket,
        @NotBlank(message = "Code is required")
        @Pattern(regexp = "\\s*\\d{6}\\s*", message = "The code is 6 digits")
        String code
) {
}
