package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Exchanges the one-time setup token from the server log for the owner's own password. */
public record SystemSetupRequest(
        @NotBlank(message = "Setup token is required")
        @Size(max = 200, message = "Setup token is not valid")
        String token,

        @NotBlank(message = "Password is required")
        @Size(min = 12, max = 72, message = "Password must be 12 to 72 characters")
        String password
) {
}
