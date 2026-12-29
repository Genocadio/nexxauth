package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

/**
 * One saved provider key: whether it has a value, and the value itself only
 * when it is not secret (a base URL, an environment name).
 */
public record PaymentKeyState(String key, boolean set, @Nullable String value) {
}
