package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * A webhook endpoint to add, or the parts of one to change (absent parts are
 * kept). Adding needs {@code url} and {@code groups}.
 *
 * @param name    a label for the console; defaults to the URL's host
 * @param url     an https URL at a public address
 * @param groups  the event groups it gets; each group goes to at most 2 endpoints
 * @param enabled false keeps the endpoint but sends it nothing
 */
public record WebhookEndpointRequest(
        @Nullable @Size(max = 60, message = "Name must be at most 60 characters") String name,
        @Nullable @Size(max = 500, message = "URL must be at most 500 characters") String url,
        @Nullable Set<WebhookEventGroup> groups,
        @Nullable Boolean enabled
) {
}
