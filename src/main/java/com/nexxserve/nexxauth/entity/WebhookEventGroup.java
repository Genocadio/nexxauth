package com.nexxserve.nexxauth.entity;

/**
 * What a webhook endpoint subscribes to. Every event belongs to one group, by
 * its name: {@code USER_STEP_*} / {@code USERS_STEP_*} to {@link #STEPS}, other
 * {@code USER_*} to {@link #USERS}, {@code PAYMENT_*} to {@link #PAYMENTS},
 * {@code NOTIFICATION_*} to {@link #NOTIFICATIONS}.
 */
public enum WebhookEventGroup {

    /** Sign-ins, revoked sessions, new devices, account changes, two-step sign-in. */
    USERS,
    /** Steps a user must or should take: required, completed, removed. */
    STEPS,
    /** Payment results and reviews. */
    PAYMENTS,
    /** Delivery reports of notifications sent for the organisation. */
    NOTIFICATIONS;

    /** The group of {@code event}, or null for one sent to a single endpoint ({@code WEBHOOK_TEST}). */
    public static WebhookEventGroup of(String event) {
        if (event.startsWith("USER_STEP_") || event.startsWith("USERS_STEP_")) return STEPS;
        if (event.startsWith("USER_")) return USERS;
        if (event.startsWith("PAYMENT_")) return PAYMENTS;
        if (event.startsWith("NOTIFICATION_")) return NOTIFICATIONS;
        return null;
    }
}
