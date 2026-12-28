package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Where a delivery goes: its organisation endpoint (URLs validated when saved,
 * and reached only at public addresses), or the deployment-wide receiver
 * ({@code app.auth-webhooks.url}) for user events of an organisation that has
 * no endpoint for them.
 */
@Component
public class WebhookTargets {

    private final String sharedUrl;

    public WebhookTargets(@Value("${app.auth-webhooks.url:}") String sharedUrl) {
        this.sharedUrl = sharedUrl == null ? "" : sharedUrl.trim();
    }

    public boolean hasSharedReceiver() {
        return !sharedUrl.isBlank();
    }

    /** Where a webhook goes; {@code tenantOwned} receivers may only be reached at public addresses. */
    public record Target(String url, boolean tenantOwned) {
    }

    /** The receiver to send to now, or why there is none. */
    public sealed interface Resolution permits Send, Unsendable {
    }

    public record Send(Target target) implements Resolution {
    }

    public record Unsendable(String reason) implements Resolution {
    }

    public Resolution resolve(WebhookDelivery delivery) {
        WebhookEndpoint endpoint = delivery.getEndpoint();
        if (endpoint != null) {
            return endpoint.isEnabled() ? new Send(new Target(endpoint.getUrl(), true))
                    : new Unsendable("Endpoint is turned off");
        }
        if (delivery.isToSharedReceiver()) {
            return hasSharedReceiver() ? new Send(new Target(sharedUrl, false))
                    : new Unsendable("No receiver configured");
        }
        return new Unsendable("Endpoint was removed");
    }
}
