package com.nexxserve.nexxauth.entity;

/**
 * Whose provider account a tenant's payments run through: NexxPay's own
 * (configured by the operator) or the tenant's own ("bring your own key").
 */
public enum PaymentMode {
    MANAGED,
    BYOK
}
