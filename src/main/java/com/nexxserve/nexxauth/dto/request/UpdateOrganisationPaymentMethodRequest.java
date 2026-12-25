package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.PaymentMode;
import jakarta.validation.constraints.NotNull;

/** A tenant's setup for one payment method. */
public record UpdateOrganisationPaymentMethodRequest(@NotNull Boolean enabled, @NotNull PaymentMode mode) {
}
