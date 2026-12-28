package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Turns an organisation user's own two-step sign-in on or off; the current password confirms it. */
public record OrgTwoFactorRequest(
        @NotNull(message = "enabled is required")
        Boolean enabled,
        @NotBlank(message = "Current password is required")
        @Size(max = 72, message = "Password must be at most 72 characters")
        String currentPassword
) {
}
