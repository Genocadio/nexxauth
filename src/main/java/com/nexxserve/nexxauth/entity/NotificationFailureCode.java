package com.nexxserve.nexxauth.entity;

/** Why a notification failed, in NexxAuth's own words (never a provider's error text). */
public enum NotificationFailureCode {
    SERVICE_UNAVAILABLE("The notification service could not be reached"),
    REJECTED("The notification service refused the message"),
    NOT_DELIVERED("The provider could not deliver the message to this address"),
    INVALID_RECIPIENT("The address or number does not exist or cannot receive messages"),
    BLOCKED("The message was blocked by the carrier, a spam filter or the recipient"),
    EXPIRED("The message could not be delivered in time (phone off or out of reach)");

    private final String message;

    NotificationFailureCode(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
