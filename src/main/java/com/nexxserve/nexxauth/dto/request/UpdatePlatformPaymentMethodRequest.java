package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotNull;

/** A platform's choice for one payment method. */
public record UpdatePlatformPaymentMethodRequest(@NotNull Boolean enabled, @NotNull Boolean allowByok) {
}
