package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.service.payment.PaymentRates;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * A method's rates, in basis points (250 = 2.5 %).
 *
 * @param providerRateBps what the provider charges NexxPay
 * @param defaultRateBps  what a platform pays unless it has its own rate
 */
public record PaymentRatesRequest(
        @NotNull @Min(0) @Max(PaymentRates.MAX_BPS) Integer providerRateBps,
        @NotNull @Min(0) @Max(PaymentRates.MAX_BPS) Integer defaultRateBps) {
}
