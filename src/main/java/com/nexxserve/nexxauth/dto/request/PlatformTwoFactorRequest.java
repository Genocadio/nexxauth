package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Turns a console account's two-step sign-in on or off; the current password confirms it. */
public record PlatformTwoFactorRequest(
        @NotNull(message = "enabled is required")
        Boolean enabled,
        @NotBlank(message = "Current password is required")
        @Size(max = 72, message = "Password must be at most 72 characters")
        String currentPassword
) {
}
