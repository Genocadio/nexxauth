package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The account's current password, confirming a security change. */
public record CurrentPasswordRequest(@NotBlank @Size(max = 72) String currentPassword) {
}
