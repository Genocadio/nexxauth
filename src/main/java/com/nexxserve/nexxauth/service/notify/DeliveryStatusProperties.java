package com.nexxserve.nexxauth.service.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * How nexxauth learns whether a notification reached its recipient.
 *
 * @param callbackSecret shared secret nexxnotify signs status callbacks with
 *                       (HMAC-SHA256); blank turns the callback endpoint off
 * @param polling        also ask nexxnotify ({@code GET /sends/{id}}) for
 *                       notifications still {@code SENT}, in case a callback is lost
 * @param trackingWindow how long after sending a notification is still
 *                       tracked; after it, {@code SENT} is its last word
 */
@ConfigurationProperties("app.nexxnotify.delivery-status")
public record DeliveryStatusProperties(String callbackSecret, boolean polling, Duration trackingWindow) {

    public DeliveryStatusProperties {
        callbackSecret = callbackSecret == null ? "" : callbackSecret.trim();
        trackingWindow = trackingWindow == null ? Duration.ofHours(24) : trackingWindow;
    }

    public boolean callbacksEnabled() {
        return !callbackSecret.isEmpty();
    }
}
