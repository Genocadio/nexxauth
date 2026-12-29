package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentMethod;

/**
 * One payment method as a platform sees it.
 *
 * @param offered   the operator offers it (only then can it be enabled)
 * @param enabled   the platform's tenants may use it
 * @param allowByok tenants may run it with their own provider keys
 * @param rateBps   what the platform pays NexxPay per payment into NexxPay's account, in basis
 *                  points (300 = 3 %); set by the system owner only
 */
public record PlatformPaymentMethodResponse(PaymentMethod method, boolean offered, boolean enabled,
                                            boolean allowByok, int rateBps) {
}
