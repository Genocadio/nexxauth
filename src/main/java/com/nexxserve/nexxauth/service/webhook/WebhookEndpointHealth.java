package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.WebhookEndpointRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Follows whether each endpoint gets its events. Every failed attempt since
 * the last success keeps {@code failingSince}; once that is older than
 * {@code app.webhooks.disable-after-failing} (3 days) the endpoint is turned
 * off, its pending deliveries end, and the platform's super users are emailed,
 * so a dead receiver stops piling up retries.
 */
@Component
public class WebhookEndpointHealth {

    private static final Logger log = LoggerFactory.getLogger(WebhookEndpointHealth.class);

    private final WebhookEndpointRepository endpoints;
    private final WebhookEndpointService endpointService;
    private final PlatformMembershipRepository memberships;
    private final NexxnotifyClient nexxnotify;
    private final AuthAuditService audit;
    private final TransactionTemplate transactions;
    private final Duration disableAfter;

    public WebhookEndpointHealth(WebhookEndpointRepository endpoints, WebhookEndpointService endpointService,
                                 PlatformMembershipRepository memberships, NexxnotifyClient nexxnotify,
                                 AuthAuditService audit, TransactionTemplate transactions,
                                 @Value("${app.webhooks.disable-after-failing:3d}") Duration disableAfter) {
        this.endpoints = endpoints;
        this.endpointService = endpointService;
        this.memberships = memberships;
        this.nexxnotify = nexxnotify;
        this.audit = audit;
        this.transactions = transactions;
        this.disableAfter = disableAfter;
    }

    /** Who to tell, and what, after an endpoint was turned off. */
    private record Notice(List<String> emails, String title, String message) {
    }

    /** After an attempt to {@code endpointId}; only writes when its state changes. */
    public void record(Long endpointId, boolean delivered, Instant now) {
        Optional<Notice> notice = Optional.ofNullable(transactions.execute(tx -> {
            WebhookEndpoint endpoint = endpoints.findById(endpointId).orElse(null);
            if (endpoint == null || !endpoint.isEnabled()) {
                return null;
            }
            if (delivered) {
                if (endpoint.getFailingSince() != null) {
                    endpoint.setFailingSince(null);
                    endpoints.save(endpoint);
                }
                return null;
            }
            if (endpoint.getFailingSince() == null) {
                endpoint.setFailingSince(now);
                endpoints.save(endpoint);
                return null;
            }
            if (endpoint.getFailingSince().plus(disableAfter).isAfter(now)) {
                return null;
            }
            return turnOff(endpoint);
        }));
        notice.ifPresent(this::send);
    }

    private Notice turnOff(WebhookEndpoint endpoint) {
        String reason = "Turned off automatically: every delivery failed for " + days(disableAfter);
        endpoint.setEnabled(false);
        endpoint.setDisabledReason(reason);
        endpoints.save(endpoint);
        endpointService.endPending(endpoint, "Endpoint was turned off automatically");
        Organisation organisation = endpoint.getOrganisation();
        audit.logPersisted(LogLevel.WARN, LogCategory.CONFIG, AuthAuditService.WEBHOOK_ENDPOINT_AUTO_DISABLED, null,
                organisation.getSlug(), organisation.getId(),
                "endpoint=" + endpoint.getName() + " url=" + endpoint.getUrl() + " failingSince="
                        + endpoint.getFailingSince());
        log.warn("Turned off webhook endpoint {} ({}) of org {}: failing since {}", endpoint.getId(),
                endpoint.getUrl(), organisation.getId(), endpoint.getFailingSince());
        List<String> emails = memberships.findByPlatformIdAndRole(organisation.getPlatform().getId(), Role.SUPER_USER)
                .stream().map(PlatformMembership::getPlatformUser).map(user -> user.getEmail()).distinct().toList();
        String message = "The webhook endpoint \"" + endpoint.getName() + "\" (" + endpoint.getUrl()
                + ") of the organisation " + organisation.getName() + " has failed every delivery since "
                + endpoint.getFailingSince() + ", so it was turned off and gets no more events. "
                + "Fix the receiver, then turn the endpoint back on in the console (Organisation > Webhooks) "
                + "and send the failed deliveries again.";
        return new Notice(emails, "webhook endpoint turned off", message);
    }

    /** After the transaction: a failed email must not undo turning the endpoint off. */
    private void send(Notice notice) {
        if (!nexxnotify.isConfigured()) {
            log.info("Email is not set up; nobody was emailed about the turned-off endpoint");
            return;
        }
        for (String email : notice.emails()) {
            try {
                nexxnotify.sendNoticeToPlatformUser(email, notice.title(), notice.message());
            } catch (RuntimeException e) {
                log.warn("Could not email a super user about a turned-off webhook endpoint: {}", e.getMessage());
            }
        }
    }

    private static String days(Duration duration) {
        long days = duration.toDays();
        return days >= 1 ? days + (days == 1 ? " day" : " days") : duration.toHours() + " hours";
    }
}
