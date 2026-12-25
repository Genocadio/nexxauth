package com.nexxserve.nexxauth.entity;

/**
 * Why a payment did not succeed, in NexxPay's own words. Providers map their
 * answers onto these, so a tenant never sees (or depends on) which provider
 * ran the payment or how it phrases errors.
 */
public enum PaymentFailureCode {
    DECLINED("The payer declined the payment"),
    INSUFFICIENT_FUNDS("The payer does not have enough funds"),
    PAYER_INVALID("The payer's account cannot receive payment requests"),
    LIMIT_EXCEEDED("The payment exceeds the payer's limits"),
    EXPIRED("The payer did not approve the payment in time"),
    METHOD_UNAVAILABLE("This payment method is not available yet"),
    PROVIDER_ERROR("The payment could not be processed; try again later");

    private final String message;

    PaymentFailureCode(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
