package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.PaymentMode;

import java.util.Map;

/**
 * The provider account a charge runs through: NexxPay's own ({@code MANAGED};
 * the provider reads the operator's settings and {@code values} is empty) or
 * the tenant's ({@code BYOK}; {@code values} are its decrypted credentials).
 */
public record ProviderCredentials(PaymentMode mode, Map<String, String> values) {

    public ProviderCredentials {
        values = Map.copyOf(values);
    }

    public static ProviderCredentials managed() {
        return new ProviderCredentials(PaymentMode.MANAGED, Map.of());
    }

    @Override
    public String toString() {
        return "ProviderCredentials[mode=" + mode + ", values=<redacted>]";
    }
}
