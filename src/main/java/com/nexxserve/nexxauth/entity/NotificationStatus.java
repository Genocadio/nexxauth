package com.nexxserve.nexxauth.entity;

/**
 * How far a notification got. Many SMS and email providers never report
 * delivery, so {@link #SENT} is often the last word: it means the provider
 * accepted the message, not that the person received it.
 */
public enum NotificationStatus {
    /** Accepted by the provider; delivery not (yet) confirmed. */
    SENT,
    /** The provider confirmed it reached the recipient. */
    DELIVERED,
    /** Not sent, or the provider reported it undeliverable; the failure code says why. */
    FAILED
}
