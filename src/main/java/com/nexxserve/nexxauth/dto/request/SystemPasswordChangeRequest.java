package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The system owner replacing their password; ends every other owner session. */
public record SystemPasswordChangeRequest(
        @NotBlank(message = "Current password is required")
        @Size(max = 72, message = "Password must be at most 72 characters")
        String currentPassword,

        @NotBlank(message = "New password is required")
        @Size(min = 12, max = 72, message = "Password must be 12 to 72 characters")
        String newPassword
) {
}
