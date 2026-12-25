package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.dto.response.WebhookDeliveryResponse;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.exception.TooManyRequestsException;
import com.nexxserve.nexxauth.mapper.WebhookDeliveryMapper;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitProperties;
import com.nexxserve.nexxauth.security.ratelimit.RateLimitService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * A tenant's view of its webhooks: what was sent, how each attempt went, and
 * sending one again or a test event to check its receiver.
 */
@Service
public class WebhookDeliveryService {

    private final WebhookDeliveryRepository repository;
    private final WebhookOutbox outbox;
    private final WebhookDeliveryMapper mapper;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;

    public WebhookDeliveryService(WebhookDeliveryRepository repository, WebhookOutbox outbox,
                                  WebhookDeliveryMapper mapper, RateLimitService rateLimits,
                                  RateLimitProperties rateLimitProperties) {
        this.repository = repository;
        this.outbox = outbox;
        this.mapper = mapper;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
    }

    /** Newest first; only those in {@code status} when it is given. */
    @Transactional(readOnly = true)
    public Page<WebhookDeliveryResponse> list(Organisation organisation, WebhookStatus status, int page, int size) {
        PageRequest pageable = PageResponse.request(page, size, Sort.unsorted());
        Page<WebhookDelivery> found = status == null
                ? repository.findPageByOrganisationIdOrderByCreatedAtDesc(organisation.getId(), pageable)
                : repository.findByOrganisationIdAndStatusOrderByCreatedAtDesc(organisation.getId(), status, pageable);
        return found.map(mapper::toSummary);
    }

    @Transactional(readOnly = true)
    public WebhookDeliveryResponse get(Organisation organisation, Long id) {
        return mapper.toDetail(find(organisation, id));
    }

    /**
     * Queues a finished delivery again with a fresh set of attempts. The body
     * and event id stay the same, so a receiver that drops repeats by id will
     * drop it too: redeliver what the receiver missed, not what it handled.
     */
    @Transactional
    public WebhookDeliveryResponse redeliver(Organisation organisation, Long id) {
        WebhookDelivery delivery = find(organisation, id);
        if (delivery.getStatus() == WebhookStatus.PENDING) {
            throw new ConflictException("This webhook is still being delivered");
        }
        delivery.setStatus(WebhookStatus.PENDING);
        delivery.setAttempts(0);
        delivery.setNextAttemptAt(Instant.now());
        delivery.setDeliveredAt(null);
        try {
            return mapper.toSummary(repository.saveAndFlush(delivery));
        } catch (ObjectOptimisticLockingFailureException changed) {
            throw new ConflictException("This webhook changed meanwhile; read it again and retry");
        }
    }

    /** Queues a {@code WEBHOOK_TEST} event for the organisation's own receiver. */
    @Transactional
    public WebhookDeliveryResponse sendTest(Organisation organisation) {
        rateLimits.tryConsume("webhook-tests:" + organisation.getId(), rateLimitProperties.getWebhookTests())
                .ifPresent(retryAfter -> {
                    throw new TooManyRequestsException("Too many test webhooks, retry in " + retryAfter + "s",
                            retryAfter);
                });
        return mapper.toSummary(outbox.testEvent(organisation)
                .orElseThrow(() -> new ConflictException("Set the organisation's webhook URL first")));
    }

    private WebhookDelivery find(Organisation organisation, Long id) {
        return repository.findByIdAndOrganisationId(id, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Webhook delivery", id));
    }
}
