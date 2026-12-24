package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Invites the account with this email to the platform; role defaults to {@code READ_ONLY}. */
public record InviteMemberRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must be at most 255 characters")
        String email,

        Role role
) {
}
