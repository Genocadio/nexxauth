package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.Organisation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Where an organisation's webhooks go: its own {@code webhookUrl} (validated
 * https), otherwise, for events that allow it, the deployment-wide receiver.
 * Payment events never allow it: the shared receiver serves every tenant, and
 * one tenant's payments must not reach a receiver others also use.
 */
@Component
public class WebhookTargets {

    private final String sharedUrl;

    public WebhookTargets(@Value("${app.auth-webhooks.url:}") String sharedUrl) {
        this.sharedUrl = sharedUrl == null ? "" : sharedUrl.trim();
    }

    /** Whether a webhook would have anywhere to go; no network lookups. */
    public boolean hasReceiver(Organisation organisation, boolean sharedAllowed) {
        return hasOwnUrl(organisation) || (sharedAllowed && !sharedUrl.isBlank());
    }

    /** Where a webhook goes; {@code tenantOwned} receivers may only be reached at public addresses. */
    public record Target(String url, boolean tenantOwned) {
    }

    /**
     * The receiver to send to now, or null. A tenant's own URL is never
     * replaced by the shared one; its addresses are checked as the connection
     * is made (see {@link PublicAddressDnsResolver}).
     */
    public Target resolve(Organisation organisation, boolean sharedAllowed) {
        if (hasOwnUrl(organisation)) {
            return new Target(organisation.getWebhookUrl(), true);
        }
        return sharedAllowed && !sharedUrl.isBlank() ? new Target(sharedUrl, false) : null;
    }

    private static boolean hasOwnUrl(Organisation organisation) {
        return organisation.getWebhookUrl() != null && !organisation.getWebhookUrl().isBlank();
    }
}
