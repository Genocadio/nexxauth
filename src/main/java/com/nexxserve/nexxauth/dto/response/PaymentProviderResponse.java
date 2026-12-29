package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/**
 * The provider that runs a payment method, as far as setting it up goes: its
 * name and the keys it needs. Payments never show it: tenants only see the
 * method, NexxPay's statuses and failure codes.
 */
public record PaymentProviderResponse(String id, String name, List<PaymentProviderField> fields) {
}
