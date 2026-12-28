package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A code from the authenticator app, to finish its setup. */
public record AuthenticatorCodeRequest(@NotBlank @Size(max = 20) String code) {
}
