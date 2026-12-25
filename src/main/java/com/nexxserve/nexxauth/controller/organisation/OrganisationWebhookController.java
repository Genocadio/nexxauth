package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import com.nexxserve.nexxauth.dto.response.WebhookDeliveryResponse;
import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.organisation.TenantBackendAccess;
import com.nexxserve.nexxauth.service.webhook.WebhookDeliveryService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The organisation's webhooks: what was sent and how, redelivery, and a test
 * event. Read by its backend (a SERVER client) or a platform member; redelivery
 * and tests by its backend or a super user.
 */
@RestController
@Tag(name = OpenApiConfig.WEBHOOKS)
@RequestMapping("/{platformSlug}/organisations/{organisationId}/webhooks")
public class OrganisationWebhookController {

    private final TenantBackendAccess access;
    private final WebhookDeliveryService deliveries;

    public OrganisationWebhookController(TenantBackendAccess access, WebhookDeliveryService deliveries) {
        this.access = access;
        this.deliveries = deliveries;
    }

    @Operation(summary = "List webhook deliveries", description = "Newest first, optionally only one status. "
            + "Who may call: your SERVER client given WEBHOOKS, or any platform member.")
    @GetMapping("/deliveries")
    public PageResponse<WebhookDeliveryResponse> list(@PathVariable String platformSlug,
                                              @PathVariable Long organisationId,
                                              @AuthenticationPrincipal OrgActor requester,
                                              @RequestParam(required = false) WebhookStatus status,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(deliveries.list(access.readable(platformSlug, organisationId, ClientService.WEBHOOKS, requester), status, page, size));
    }

    @Operation(summary = "Get a webhook delivery", description = "Its attempts, last error and next try. "
            + "Who may call: your SERVER client given WEBHOOKS, or any platform member.")
    @GetMapping("/deliveries/{deliveryId}")
    public WebhookDeliveryResponse get(@PathVariable String platformSlug,
                                       @PathVariable Long organisationId,
                                       @PathVariable Long deliveryId,
                                       @AuthenticationPrincipal OrgActor requester) {
        return deliveries.get(access.readable(platformSlug, organisationId, ClientService.WEBHOOKS, requester), deliveryId);
    }

    @Operation(summary = "Send a delivery again", description = "Queues the same event (same id and body) "
            + "for another round of attempts; a receiver that drops repeats by id drops it too. "
            + "Who may call: your SERVER client given WEBHOOKS, or a platform super user.")
    @ApiResponse(responseCode = "202", description = "Queued; the dispatcher sends it within seconds")
    @ApiResponse(responseCode = "409", description = "It is still being delivered, or changed meanwhile")
    @PostMapping("/deliveries/{deliveryId}/redeliver")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WebhookDeliveryResponse redeliver(@PathVariable String platformSlug,
                                             @PathVariable Long organisationId,
                                             @PathVariable Long deliveryId,
                                             @AuthenticationPrincipal OrgActor requester) {
        return deliveries.redeliver(access.writable(platformSlug, organisationId, ClientService.WEBHOOKS, requester), deliveryId);
    }

    @Operation(summary = "Send a test event", description = "Posts a WEBHOOK_TEST event to your receiver "
            + "to check its URL and signature checks. Who may call: your SERVER client given WEBHOOKS, or a platform super user.")
    @ApiResponse(responseCode = "202", description = "Queued; the dispatcher sends it within seconds")
    @ApiResponse(responseCode = "409", description = "The organisation has no webhook receiver set")
    @ApiResponse(responseCode = "429", description = "Too many test events; see `Retry-After`")
    @PostMapping("/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WebhookDeliveryResponse test(@PathVariable String platformSlug,
                                        @PathVariable Long organisationId,
                                        @AuthenticationPrincipal OrgActor requester) {
        return deliveries.sendTest(access.writable(platformSlug, organisationId, ClientService.WEBHOOKS, requester));
    }
}
