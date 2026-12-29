package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Provider keys for one method, the fields the provider asks for (its
 * {@code fields}), e.g. {@code {"apiUser": "...", "apiKey": "..."}}. A field
 * sent blank keeps its saved value. Stored encrypted; secret ones are never
 * returned.
 */
public record PaymentCredentialsRequest(
        @NotEmpty
        @Size(max = 20)
        Map<@Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,49}") String, @NotNull @Size(max = 4000) String> credentials) {
}
