package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Sets a new password for a console account with the emailed reset code. */
public record PlatformPasswordResetConfirmRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must be at most 255 characters")
        String email,
        @NotBlank(message = "Code is required")
        @Pattern(regexp = "\\s*\\d{6}\\s*", message = "The code is 6 digits")
        String code,
        @NotBlank(message = "New password is required")
        @ValidPassword
        String newPassword
) {
}
