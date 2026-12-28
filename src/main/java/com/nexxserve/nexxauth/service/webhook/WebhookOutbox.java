package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.repository.WebhookEndpointRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Queues lifecycle events for the tenant's receiver. The delivery row is
 * written in the caller's transaction, so an event is sent exactly when the
 * change it reports is committed, and no request waits on a receiver:
 * {@link WebhookDispatcher} sends and retries it.
 *
 * <p>Body: {@code {"version": 1, "id": eventId, "event": ..., "createdAt": ..., "data": {...}}};
 * {@link WebhookEventCatalog} lists the events and their data.
 */
@Component
public class WebhookOutbox {

    private final WebhookDeliveryRepository repository;
    private final WebhookEndpointRepository endpoints;
    private final WebhookTargets targets;
    private final ObjectMapper objectMapper;

    public WebhookOutbox(WebhookDeliveryRepository repository, WebhookEndpointRepository endpoints,
                         WebhookTargets targets, ObjectMapper objectMapper) {
        this.repository = repository;
        this.endpoints = endpoints;
        this.targets = targets;
        this.objectMapper = objectMapper;
    }

    public void userSignedIn(OrganisationUser user) {
        userEvent(user, "USER_SIGNED_IN", "LOGIN");
    }

    public void userSessionRevoked(OrganisationUser user, String reason) {
        userEvent(user, "USER_SESSION_REVOKED", reason == null || reason.isBlank() ? "LOGOUT" : reason);
    }

    public void securityEvent(OrganisationUser user, String event, String reason) {
        userEvent(user, event, reason == null || reason.isBlank() ? "SECURITY" : reason);
    }

    /**
     * A step changed for one user: {@code USER_STEP_REQUIRED} (with its level
     * and deadline), {@code USER_STEP_COMPLETED} or {@code USER_STEP_REMOVED}.
     */
    public void stepEvent(OrganisationUser user, String event, String action, @Nullable String level,
                          @Nullable Instant deadline) {
        if (user == null || user.getId() == null) return;
        Organisation organisation = user.getOrganisation();
        if (organisation == null || organisation.getId() == null) return;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", user.getId());
        data.put("orgId", organisation.getId());
        data.put("reason", action);
        data.put("action", action);
        if (level != null) data.put("level", level);
        if (deadline != null) data.put("deadline", deadline.toString());
        enqueue(organisation, String.valueOf(user.getId()), event, action, data, true, null);
    }

    /**
     * A step put on many users at once ({@code USERS_STEP_REQUIRED}), when the
     * organisation starts requiring verification of existing accounts: one
     * event with the count, not one per user.
     */
    public void bulkStepEvent(Organisation organisation, String event, String action, @Nullable String level,
                              @Nullable Instant deadline, int users) {
        if (organisation == null || organisation.getId() == null || users == 0) return;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orgId", organisation.getId());
        data.put("reason", action);
        data.put("action", action);
        if (level != null) data.put("level", level);
        if (deadline != null) data.put("deadline", deadline.toString());
        data.put("users", users);
        enqueue(organisation, String.valueOf(organisation.getId()), event, action, data, true, null);
    }

    /**
     * A payment reached its final status ({@code PAYMENT_SUCCEEDED},
     * {@code PAYMENT_FAILED}, {@code PAYMENT_EXPIRED}) or needs review. Only
     * ever sent to the organisation's own receiver.
     */
    public void paymentEvent(Organisation organisation, Long paymentId, String event, String status,
                             Map<String, Object> data) {
        enqueue(organisation, String.valueOf(paymentId), event, status, data, false, null);
    }

    /** A notification's delivery report; to the organisation's own receiver only. */
    public void notificationEvent(Organisation organisation, Long notificationId, String event, String status,
                                  Map<String, Object> data) {
        enqueue(organisation, String.valueOf(notificationId), event, status, data, false, null);
    }

    /** A {@code WEBHOOK_TEST} for every turned-on endpoint; empty when there is none. */
    public List<WebhookDelivery> testEvent(Organisation organisation) {
        return enqueue(organisation, String.valueOf(organisation.getId()), "WEBHOOK_TEST", "TEST",
                testData(organisation), false, null);
    }

    /** A {@code WEBHOOK_TEST} for one endpoint, turned on or not. */
    public WebhookDelivery testEvent(Organisation organisation, WebhookEndpoint endpoint) {
        return enqueue(organisation, String.valueOf(organisation.getId()), "WEBHOOK_TEST", "TEST",
                testData(organisation), false, endpoint).getFirst();
    }

    private static Map<String, Object> testData(Organisation organisation) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orgId", organisation.getId());
        data.put("message", "Your receiver is set up");
        return data;
    }

    private void userEvent(OrganisationUser user, String event, String reason) {
        if (user == null || user.getId() == null) return;
        Organisation organisation = user.getOrganisation();
        if (organisation == null || organisation.getId() == null) return;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", user.getId());
        data.put("orgId", organisation.getId());
        data.put("reason", reason);
        enqueue(organisation, String.valueOf(user.getId()), event, reason, data, true, null);
    }

    /**
     * Writes one delivery per receiver: {@code only}, else each turned-on
     * endpoint subscribed to the event's group (all of them for an event with
     * no group), else the deployment-wide receiver when {@code sharedAllowed}.
     * Every copy has the same event id and body. Empty when nobody gets it.
     */
    private List<WebhookDelivery> enqueue(Organisation organisation, String subject, String event, String reason,
                                          Map<String, Object> data, boolean sharedAllowed,
                                          @Nullable WebhookEndpoint only) {
        WebhookEventGroup group = WebhookEventGroup.of(event);
        List<WebhookEndpoint> receivers = only != null ? List.of(only)
                : endpoints.findByOrganisationIdOrderByCreatedAtAscIdAsc(organisation.getId()).stream()
                        .filter(WebhookEndpoint::isEnabled)
                        .filter(endpoint -> group == null || endpoint.getGroups().contains(group))
                        .toList();
        boolean toShared = receivers.isEmpty() && sharedAllowed && targets.hasSharedReceiver();
        if (receivers.isEmpty() && !toShared) {
            return List.of();
        }
        Instant now = Instant.now();
        String eventId = UUID.randomUUID().toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", WebhookEventCatalog.VERSION);
        body.put("id", eventId);
        body.put("event", event);
        body.put("createdAt", now.toString());
        body.put("data", data);
        String payload = objectMapper.writeValueAsString(body);

        List<WebhookDelivery> written = new ArrayList<>();
        if (toShared) {
            written.add(write(organisation, null, eventId, event, subject, reason, payload, sharedAllowed, now));
        }
        for (WebhookEndpoint endpoint : receivers) {
            written.add(write(organisation, endpoint, eventId, event, subject, reason, payload, sharedAllowed, now));
        }
        return written;
    }

    /** One copy of an event, for {@code endpoint} (null: the deployment-wide receiver). */
    private WebhookDelivery write(Organisation organisation, @Nullable WebhookEndpoint endpoint, String eventId,
                                  String event, String subject, String reason, String payload,
                                  boolean sharedAllowed, Instant now) {
        WebhookDelivery delivery = new WebhookDelivery();
        delivery.setOrganisation(organisation);
        delivery.setEndpoint(endpoint);
        delivery.setToSharedReceiver(endpoint == null);
        delivery.setEventId(eventId);
        delivery.setEvent(event);
        delivery.setSubject(subject);
        delivery.setReason(reason);
        delivery.setPayload(payload);
        delivery.setSharedReceiverAllowed(sharedAllowed);
        delivery.setStatus(WebhookStatus.PENDING);
        delivery.setNextAttemptAt(now);
        return repository.save(delivery);
    }
}
