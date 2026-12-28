package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Finishes a sign-in: the challenge's ticket, and the app's code or a recovery code. */
public record AuthenticatorSignInRequest(@NotBlank @Size(max = 100) String ticket,
                                         @NotBlank @Size(max = 20) String code) {
}
