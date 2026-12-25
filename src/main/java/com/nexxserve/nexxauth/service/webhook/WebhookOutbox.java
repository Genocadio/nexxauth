package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Queues lifecycle events for the tenant's receiver. The delivery row is
 * written in the caller's transaction, so an event is sent exactly when the
 * change it reports is committed, and no request waits on a receiver:
 * {@link WebhookDispatcher} sends and retries it.
 *
 * <p>Body: {@code {"id": eventId, "event": ..., "createdAt": ..., "data": {...}}}.
 */
@Component
public class WebhookOutbox {

    private final WebhookDeliveryRepository repository;
    private final WebhookTargets targets;
    private final ObjectMapper objectMapper;

    public WebhookOutbox(WebhookDeliveryRepository repository, WebhookTargets targets, ObjectMapper objectMapper) {
        this.repository = repository;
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
     * A payment reached its final status ({@code PAYMENT_SUCCEEDED},
     * {@code PAYMENT_FAILED}, {@code PAYMENT_EXPIRED}) or needs review. Only
     * ever sent to the organisation's own receiver.
     */
    public void paymentEvent(Organisation organisation, Long paymentId, String event, String status,
                             Map<String, Object> data) {
        enqueue(organisation, String.valueOf(paymentId), event, status, data, false);
    }

    /** A notification's delivery report; to the organisation's own receiver only. */
    public void notificationEvent(Organisation organisation, Long notificationId, String event, String status,
                                  Map<String, Object> data) {
        enqueue(organisation, String.valueOf(notificationId), event, status, data, false);
    }

    /** A {@code WEBHOOK_TEST} for the organisation's own receiver; empty when it has none. */
    public Optional<WebhookDelivery> testEvent(Organisation organisation) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orgId", organisation.getId());
        data.put("message", "Your receiver is set up");
        return Optional.ofNullable(enqueue(organisation, String.valueOf(organisation.getId()), "WEBHOOK_TEST",
                "TEST", data, false));
    }

    private void userEvent(OrganisationUser user, String event, String reason) {
        if (user == null || user.getId() == null) return;
        Organisation organisation = user.getOrganisation();
        if (organisation == null || organisation.getId() == null) return;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", user.getId());
        data.put("orgId", organisation.getId());
        data.put("reason", reason);
        enqueue(organisation, String.valueOf(user.getId()), event, reason, data, true);
    }

    /** Writes the delivery; null when there is no receiver to send it to. */
    private WebhookDelivery enqueue(Organisation organisation, String subject, String event, String reason,
                                    Map<String, Object> data, boolean sharedAllowed) {
        if (!targets.hasReceiver(organisation, sharedAllowed)) {
            return null;
        }
        Instant now = Instant.now();
        String eventId = UUID.randomUUID().toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", eventId);
        body.put("event", event);
        body.put("createdAt", now.toString());
        body.put("data", data);

        WebhookDelivery delivery = new WebhookDelivery();
        delivery.setOrganisation(organisation);
        delivery.setEventId(eventId);
        delivery.setEvent(event);
        delivery.setSubject(subject);
        delivery.setReason(reason);
        delivery.setPayload(objectMapper.writeValueAsString(body));
        delivery.setSharedReceiverAllowed(sharedAllowed);
        delivery.setStatus(WebhookStatus.PENDING);
        delivery.setNextAttemptAt(now);
        return repository.save(delivery);
    }
}
