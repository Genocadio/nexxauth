package com.nexxserve.nexxauth.entity;

/**
 * Lifecycle of one payment. It starts {@link #PENDING} and ends in exactly one
 * of the other three, which never change again.
 */
public enum PaymentStatus {
    /** Waiting for the provider or the payer (e.g. approving a MoMo prompt). */
    PENDING,
    SUCCEEDED,
    /** Refused; the payment's failure code says why. */
    FAILED,
    /** No final answer arrived in time; nothing was collected. */
    EXPIRED;

    public boolean isFinal() {
        return this != PENDING;
    }
}
