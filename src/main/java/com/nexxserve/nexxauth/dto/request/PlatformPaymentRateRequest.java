package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.service.payment.PaymentRates;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;

/** A platform's own rate for a method, in basis points (300 = 3 %); null: back to the default. */
public record PlatformPaymentRateRequest(@Nullable @Min(0) @Max(PaymentRates.MAX_BPS) Integer rateBps) {
}
