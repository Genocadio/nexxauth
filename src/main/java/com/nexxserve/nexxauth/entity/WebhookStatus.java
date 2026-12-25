package com.nexxserve.nexxauth.entity;

/** Where one webhook to a tenant stands. */
public enum WebhookStatus {
    /** Waiting for its first or next attempt. */
    PENDING,
    /** The receiver answered 2xx. */
    DELIVERED,
    /** Every attempt failed, or the tenant no longer has a receiver. */
    FAILED
}
