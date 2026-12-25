package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentMethod;

/**
 * One payment method as a platform sees it.
 *
 * @param offered   the operator offers it (only then can it be enabled)
 * @param enabled   the platform's tenants may use it
 * @param allowByok tenants may run it with their own provider keys
 */
public record PlatformPaymentMethodResponse(PaymentMethod method, boolean offered, boolean enabled,
                                            boolean allowByok) {
}
