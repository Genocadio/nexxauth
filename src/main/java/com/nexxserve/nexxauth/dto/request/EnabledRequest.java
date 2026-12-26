package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotNull;

/** Turns something on or off. */
public record EnabledRequest(@NotNull(message = "enabled is required") Boolean enabled) {
}
