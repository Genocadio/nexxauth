package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.StatusCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Optional;

/**
 * Applies a delivery report nexxnotify pushed. The callback must name the
 * tenant the send was made for, so a report can never change another
 * organisation's record; unknown sends and statuses are acknowledged and
 * dropped, so nexxnotify does not retry them forever.
 */
@Service
public class StatusCallbackService {

    private static final Logger log = LoggerFactory.getLogger(StatusCallbackService.class);

    private final StatusCallbackVerifier verifier;
    private final NotificationDeliveryRepository repository;
    private final NotificationTracker tracker;
    private final ObjectMapper objectMapper;

    public StatusCallbackService(StatusCallbackVerifier verifier, NotificationDeliveryRepository repository,
                                 NotificationTracker tracker, ObjectMapper objectMapper) {
        this.verifier = verifier;
        this.repository = repository;
        this.tracker = tracker;
        this.objectMapper = objectMapper;
    }

    /** Verifies, then applies; returns whether a notification changed. */
    public boolean receive(String timestamp, String signature, byte[] body) {
        Instant now = Instant.now();
        verifier.verify(timestamp, signature, body, now);
        StatusCallback callback = parse(body);
        Optional<DeliveryReport> report = DeliveryReport.fromNexxnotify(callback.status(), callback.error_code());
        Optional<NotificationDelivery> delivery = repository.findFirstBySendId(callback.send_id());
        if (report.isEmpty() || delivery.isEmpty()) {
            log.debug("Ignoring nexxnotify callback for send {} (status {})", callback.send_id(), callback.status());
            return false;
        }
        if (!belongsTo(delivery.get(), callback)) {
            log.warn("nexxnotify callback for send {} names tenant {} / channel {}, which do not match; ignored",
                    callback.send_id(), callback.tenant_id(), callback.channel());
            return false;
        }
        return tracker.apply(delivery.get(), report.get(), now);
    }

    private StatusCallback parse(byte[] body) {
        StatusCallback callback;
        try {
            callback = objectMapper.readValue(body, StatusCallback.class);
        } catch (JacksonException malformed) {
            throw new BadRequestException("Malformed callback body");
        }
        if (callback == null || isBlank(callback.send_id()) || callback.send_id().length() > 100
                || isBlank(callback.tenant_id()) || isBlank(callback.status())) {
            throw new BadRequestException("send_id, tenant_id and status are required");
        }
        return callback;
    }

    private static boolean belongsTo(NotificationDelivery delivery, StatusCallback callback) {
        boolean sameTenant = String.valueOf(delivery.getOrganisation().getId()).equals(callback.tenant_id());
        boolean sameChannel = callback.channel() == null
                || delivery.getChannel().name().equalsIgnoreCase(callback.channel());
        return sameTenant && sameChannel;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
