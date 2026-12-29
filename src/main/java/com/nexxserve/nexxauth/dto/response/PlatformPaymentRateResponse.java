package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import org.jspecify.annotations.Nullable;

/**
 * What one platform pays for one method, in basis points (250 = 2.5 %), as the
 * system owner sees it.
 *
 * @param rateBps         what the platform pays: its own rate, else the default
 * @param customRateBps   its own rate, when the owner set one
 * @param defaultRateBps  the method's default rate
 * @param providerRateBps what the provider charges NexxPay
 * @param marginBps       NexxPay's share: rate less the provider's (may be negative)
 */
public record PlatformPaymentRateResponse(PaymentMethod method, int rateBps, @Nullable Integer customRateBps,
                                          int defaultRateBps, int providerRateBps, int marginBps) {
}
