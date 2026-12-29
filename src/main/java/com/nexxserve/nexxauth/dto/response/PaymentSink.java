package com.nexxserve.nexxauth.dto.response;

/** Where a payment's money lands. */
public enum PaymentSink {
    /** NexxPay's own provider account ({@code MANAGED}): NexxPay owes the organisation its net. */
    NEXXPAY,
    /** The organisation's own provider account ({@code BYOK}): nothing passes through NexxPay. */
    ORGANISATION
}
