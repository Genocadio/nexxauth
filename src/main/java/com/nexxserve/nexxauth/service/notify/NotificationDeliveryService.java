package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.service.monitoring.OperationsMetrics;
import com.nexxserve.nexxauth.dto.response.NotificationDeliveryResponse;
import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.NotificationDeliveryMapper;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Records every code or link sent on an organisation's behalf and how far it
 * got, so the tenant can see it in the console or over the API, whatever the
 * provider behind nexxnotify reports (or does not).
 */
@Service
public class NotificationDeliveryService {

    private final NotificationDeliveryRepository repository;
    private final NotificationDeliveryMapper mapper;
    private final NotificationTracker tracker;
    private final OperationsMetrics metrics;

    public NotificationDeliveryService(NotificationDeliveryRepository repository,
                                       NotificationDeliveryMapper mapper, NotificationTracker tracker,
                                       OperationsMetrics metrics) {
        this.metrics = metrics;
        this.repository = repository;
        this.mapper = mapper;
        this.tracker = tracker;
    }

    /** What one send is about. */
    public record Send(Organisation organisation, VerificationPurpose purpose, VerificationChannel channel,
                       VerificationDelivery delivery, String recipient) {
    }

    /**
     * Stores the outcome in its own transaction: a failed send makes the
     * caller roll back, and a sent one must be on record even if it does.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSent(Send send, SendReceipt receipt) {
        NotificationDelivery delivery = newDelivery(send);
        Instant now = Instant.now();
        delivery.setStatus(receipt == null ? NotificationStatus.SENT : receipt.status());
        delivery.setSendId(receipt == null ? null : receipt.sendId());
        delivery.setCompletedAt(delivery.getStatus() == NotificationStatus.DELIVERED ? now : null);
        delivery.setNextCheckAt(tracker.firstCheck(delivery.getStatus(), delivery.getSendId(), now));
        repository.save(delivery);
        if (delivery.getStatus() == NotificationStatus.DELIVERED) {
            metrics.notificationFinished(NotificationStatus.DELIVERED, null);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailed(Send send, NotificationFailureCode code) {
        NotificationDelivery delivery = newDelivery(send);
        delivery.setStatus(NotificationStatus.FAILED);
        delivery.setFailureCode(code);
        delivery.setCompletedAt(Instant.now());
        repository.save(delivery);
        metrics.notificationFinished(NotificationStatus.FAILED, code);
    }

    /** Newest first, narrowed by whichever filters are given. */
    @Transactional(readOnly = true)
    public Page<NotificationDeliveryResponse> list(Organisation organisation, Filter filter, int page, int size) {
        PageRequest pageable = PageResponse.request(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return repository.findAll(filter.toSpecification(organisation.getId()), pageable).map(mapper::toResponse);
    }

    @Transactional(readOnly = true)
    public NotificationDeliveryResponse get(Organisation organisation, Long id) {
        return repository.findByIdAndOrganisationId(id, organisation.getId())
                .map(mapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Notification", id));
    }

    /** Optional list filters; null means any. {@code recipient} must be normalized. */
    public record Filter(NotificationStatus status, VerificationChannel channel, VerificationPurpose purpose,
                         String recipient) {

        Specification<NotificationDelivery> toSpecification(Long organisationId) {
            return (root, query, cb) -> {
                var where = cb.equal(root.get("organisation").get("id"), organisationId);
                if (status != null) where = cb.and(where, cb.equal(root.get("status"), status));
                if (channel != null) where = cb.and(where, cb.equal(root.get("channel"), channel));
                if (purpose != null) where = cb.and(where, cb.equal(root.get("purpose"), purpose));
                if (recipient != null) where = cb.and(where, cb.equal(root.get("recipient"), recipient));
                return where;
            };
        }
    }

    private static NotificationDelivery newDelivery(Send send) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setOrganisation(send.organisation());
        delivery.setPurpose(send.purpose());
        delivery.setChannel(send.channel());
        delivery.setDelivery(send.delivery());
        delivery.setRecipient(send.recipient());
        return delivery;
    }
}
