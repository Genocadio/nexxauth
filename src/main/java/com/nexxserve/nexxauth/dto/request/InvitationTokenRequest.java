package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The secret token of an invitation link, sent in the body so it stays out of URLs and access logs. */
public record InvitationTokenRequest(
        @NotBlank(message = "Invitation token is required")
        @Size(max = 100, message = "Invitation token is invalid")
        String token
) {
}
