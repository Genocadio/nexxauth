package com.nexxserve.nexxauth.entity;

/** What caused a payment's status to be recorded. */
public enum PaymentEventSource {
    /** The tenant's request created the payment. */
    API,
    /** The provider's answer to the charge, or its callback. */
    PROVIDER,
    /** NexxPay asked the provider, for providers that do not call back. */
    STATUS_CHECK,
    /** NexxPay itself, e.g. expiring a payment nobody approved. */
    SYSTEM
}
