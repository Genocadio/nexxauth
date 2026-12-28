package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.dto.response.WebhookEventsResponse;
import com.nexxserve.nexxauth.dto.response.WebhookEventsResponse.Event;
import com.nexxserve.nexxauth.dto.response.WebhookEventsResponse.Field;
import com.nexxserve.nexxauth.entity.WebhookEventGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * The webhook events NexxAuth sends and the {@code data} of each: what
 * receivers can rely on. A new event or field is added here with it; a test
 * checks every event belongs to the group its name says.
 */
public final class WebhookEventCatalog {

    /** The body version: bump it only for a change that could break a receiver. */
    public static final int VERSION = 1;

    private static final Field USER_ID = req("userId", "integer", "the organisation user");
    private static final Field ORG_ID = req("orgId", "integer", "the organisation");

    private static final List<Event> EVENTS = build();

    private WebhookEventCatalog() {
    }

    public static WebhookEventsResponse response() {
        return new WebhookEventsResponse(VERSION, EVENTS);
    }

    public static List<Event> events() {
        return EVENTS;
    }

    private static List<Event> build() {
        List<Event> events = new ArrayList<>();
        Field userReason = req("reason", "string", "why");
        events.add(new Event("USER_SIGNED_IN", WebhookEventGroup.USERS, "A user signed in and got a session.",
                List.of(USER_ID, ORG_ID, req("reason", "string", "LOGIN"))));
        events.add(new Event("USER_SESSION_REVOKED", WebhookEventGroup.USERS,
                "A user's sessions ended: drop any you cache.",
                List.of(USER_ID, ORG_ID, req("reason", "string",
                        "LOGOUT, PASSWORD_CHANGED, USER_UPDATED (roles, disabled, sign-in requirements), "
                                + "USER_DELETED or ACCOUNT_CLAIMED_BY_ADDRESS_OWNER"))));
        events.add(new Event("USER_NEW_DEVICE", WebhookEventGroup.USERS,
                "A sign-in from a device not seen before (when the client asks for it).",
                List.of(USER_ID, ORG_ID, req("reason", "string", "a sentence with the IP"))));
        events.add(new Event("USER_TWO_FACTOR_ENABLED", WebhookEventGroup.USERS,
                "The user turned on two-step sign-in.", List.of(USER_ID, ORG_ID, req("reason", "string", "SELF"))));
        events.add(new Event("USER_TWO_FACTOR_DISABLED", WebhookEventGroup.USERS,
                "Two-step sign-in was turned off.",
                List.of(USER_ID, ORG_ID, req("reason", "string", "SELF, or ADMIN for an administrator"))));

        Field action = req("action", "string", "CHANGE_PASSWORD, VERIFY_EMAIL or VERIFY_PHONE");
        Field level = req("level", "string", "REQUIRED (blocks now) or REQUIRED_SOON (blocks at deadline)");
        Field deadline = opt("deadline", "string (ISO-8601)", "for REQUIRED_SOON: when it starts blocking");
        events.add(new Event("USER_STEP_REQUIRED", WebhookEventGroup.STEPS,
                "A required step was put on a user (by an administrator).",
                List.of(USER_ID, ORG_ID, action, level, deadline, userReason)));
        events.add(new Event("USER_STEP_COMPLETED", WebhookEventGroup.STEPS, "The user did a required step.",
                List.of(USER_ID, ORG_ID, action, userReason)));
        events.add(new Event("USER_STEP_REMOVED", WebhookEventGroup.STEPS,
                "An administrator lifted a required step.", List.of(USER_ID, ORG_ID, action, userReason)));
        Field users = req("users", "integer", "how many accounts");
        events.add(new Event("USERS_STEP_REQUIRED", WebhookEventGroup.STEPS,
                "The organisation started requiring verification of its existing accounts.",
                List.of(ORG_ID, req("action", "string", "VERIFY_EMAIL or VERIFY_PHONE"), level, deadline, users,
                        userReason)));
        events.add(new Event("USERS_STEP_REMOVED", WebhookEventGroup.STEPS,
                "The organisation stopped requiring that verification.",
                List.of(ORG_ID, req("action", "string", "VERIFY_EMAIL or VERIFY_PHONE"), users, userReason)));

        List<Field> payment = List.of(req("paymentId", "integer", "the payment"), ORG_ID,
                req("status", "string", "PENDING, SUCCEEDED, FAILED or EXPIRED"),
                req("needsReview", "boolean", "money may have moved after the payment ended"),
                req("method", "string", "MOMO, AIRTEL_MONEY or CARD"),
                req("amount", "integer", "in the currency's minor unit"),
                req("currency", "string", "ISO 4217"),
                opt("reference", "string", "your reference"),
                opt("failureCode", "string", "why it failed"),
                opt("failureReason", "string", "the same, in words"));
        events.add(new Event("PAYMENT_SUCCEEDED", WebhookEventGroup.PAYMENTS, "The payer paid.", payment));
        events.add(new Event("PAYMENT_FAILED", WebhookEventGroup.PAYMENTS, "The payment failed.", payment));
        events.add(new Event("PAYMENT_EXPIRED", WebhookEventGroup.PAYMENTS,
                "Nobody answered in time.", payment));
        events.add(new Event("PAYMENT_NEEDS_REVIEW", WebhookEventGroup.PAYMENTS,
                "A provider reported success after the payment had ended: refund or reconcile.", payment));
        events.add(new Event("PAYMENT_REVIEWED", WebhookEventGroup.PAYMENTS,
                "Someone settled a payment that needed review.", payment));

        List<Field> notification = List.of(req("notificationId", "integer", "the notification"), ORG_ID,
                req("purpose", "string", "what it was sent for"),
                req("channel", "string", "EMAIL or SMS"),
                req("recipient", "string", "the email address or phone number it went to"),
                req("status", "string", "DELIVERED or FAILED"),
                opt("failureCode", "string", "why it failed"),
                opt("failureReason", "string", "the same, in words"));
        events.add(new Event("NOTIFICATION_DELIVERED", WebhookEventGroup.NOTIFICATIONS,
                "The provider confirmed delivery.", notification));
        events.add(new Event("NOTIFICATION_FAILED", WebhookEventGroup.NOTIFICATIONS,
                "It could not be delivered: offer another channel.", notification));

        events.add(new Event("WEBHOOK_TEST", null, "A test, sent from the console or the API; no group.",
                List.of(ORG_ID, req("message", "string", "a fixed sentence"))));
        return List.copyOf(events);
    }

    private static Field req(String name, String type, String description) {
        return new Field(name, type, false, description);
    }

    private static Field opt(String name, String type, String description) {
        return new Field(name, type, true, description);
    }
}
