package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentStatus;

/**
 * What a provider answered, translated into NexxPay's terms. A provider maps
 * its own codes onto a {@link PaymentFailureCode}; its raw text stays in its
 * own logs and never reaches the tenant.
 */
public record ProviderResult(PaymentStatus status, String providerReference, PaymentFailureCode failureCode) {

    public ProviderResult {
        if (status == PaymentStatus.FAILED && failureCode == null) {
            throw new IllegalArgumentException("A failed payment needs a failure code");
        }
    }

    public static ProviderResult succeeded(String providerReference) {
        return new ProviderResult(PaymentStatus.SUCCEEDED, providerReference, null);
    }

    /** Accepted, waiting for the payer or the provider to finish. */
    public static ProviderResult pending(String providerReference) {
        return new ProviderResult(PaymentStatus.PENDING, providerReference, null);
    }

    public static ProviderResult failed(String providerReference, PaymentFailureCode code) {
        return new ProviderResult(PaymentStatus.FAILED, providerReference, code);
    }
}
