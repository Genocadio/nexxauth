package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

/** Whether the provider accepted the keys (no money moves); {@code message} says why not. */
public record PaymentKeysTestResponse(boolean ok, @Nullable String message) {
}
