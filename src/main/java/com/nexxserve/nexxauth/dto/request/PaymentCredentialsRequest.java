package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * A tenant's own provider credentials for one method (BYOK), e.g.
 * {@code {"apiUser": "...", "apiKey": "...", "subscriptionKey": "..."}}. The
 * fields each provider needs come with its integration; they are stored
 * encrypted and never returned.
 */
public record PaymentCredentialsRequest(
        @NotEmpty
        @Size(max = 20)
        Map<@Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,49}") String, @NotBlank @Size(max = 4000) String> credentials) {
}
