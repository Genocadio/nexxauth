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
import com.nexxserve.nexxauth.dto.request.WebhookEndpointRequest;
import com.nexxserve.nexxauth.dto.response.WebhookEndpointResponse;
import com.nexxserve.nexxauth.dto.response.WebhookEndpointsResponse;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.service.webhook.WebhookEndpointService;
import com.nexxserve.nexxauth.service.webhook.WebhookEventCatalog;
import com.nexxserve.nexxauth.dto.response.WebhookEventsResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    private static final String ENDPOINTS = "Webhook endpoints";

    private final TenantBackendAccess access;
    private final WebhookDeliveryService deliveries;
    private final WebhookEndpointService endpoints;

    public OrganisationWebhookController(TenantBackendAccess access, WebhookDeliveryService deliveries,
                                         WebhookEndpointService endpoints) {
        this.access = access;
        this.deliveries = deliveries;
        this.endpoints = endpoints;
    }

    @Operation(summary = "List webhook events", description = "Every event, its group and the fields of "
            + "its data, with the body version. Who may call: your SERVER client given WEBHOOKS, or any platform member.")
    @GetMapping("/events")
    public WebhookEventsResponse events(@PathVariable String platformSlug, @PathVariable Long organisationId,
                                        @AuthenticationPrincipal OrgActor requester) {
        access.readable(platformSlug, organisationId, ClientService.WEBHOOKS, requester);
        return WebhookEventCatalog.response();
    }

    @Operation(summary = "List webhook endpoints", description = "Oldest first, with the limits: at most 5 "
            + "endpoints, each event group sent to at most 2. "
            + "Who may call: your SERVER client given WEBHOOKS, or any platform member.")
    @GetMapping("/endpoints")
    public WebhookEndpointsResponse listEndpoints(@PathVariable String platformSlug,
                                                  @PathVariable Long organisationId,
                                                  @AuthenticationPrincipal OrgActor requester) {
        return endpoints.list(access.readable(platformSlug, organisationId, ClientService.WEBHOOKS, requester));
    }

    @Operation(summary = "Add a webhook endpoint", description = "An https URL at a public address and the "
            + "event groups it gets. 400 past 5 endpoints, or when a group already goes to 2; 409 for a URL "
            + "already used. Who may call: a platform super user, in the console only.")
    @PostMapping("/endpoints")
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookEndpointResponse addEndpoint(@PathVariable String platformSlug,
                                               @PathVariable Long organisationId,
                                               @AuthenticationPrincipal OrgActor requester,
                                               @Valid @RequestBody WebhookEndpointRequest request) {
        return endpoints.create(access.consoleOnly(platformSlug, organisationId, requester, ENDPOINTS), request,
                requester);
    }

    @Operation(summary = "Change a webhook endpoint", description = "Only the parts sent change. Turning it "
            + "off ends its pending deliveries (they can be sent again later). "
            + "Who may call: a platform super user, in the console only.")
    @PatchMapping("/endpoints/{endpointId}")
    public WebhookEndpointResponse updateEndpoint(@PathVariable String platformSlug,
                                                  @PathVariable Long organisationId,
                                                  @PathVariable Long endpointId,
                                                  @AuthenticationPrincipal OrgActor requester,
                                                  @Valid @RequestBody WebhookEndpointRequest request) {
        return endpoints.update(access.consoleOnly(platformSlug, organisationId, requester, ENDPOINTS), endpointId,
                request, requester);
    }

    @Operation(summary = "Remove a webhook endpoint", description = "Its pending deliveries end; past ones "
            + "stay in the delivery list. Who may call: a platform super user, in the console only.")
    @DeleteMapping("/endpoints/{endpointId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeEndpoint(@PathVariable String platformSlug,
                               @PathVariable Long organisationId,
                               @PathVariable Long endpointId,
                               @AuthenticationPrincipal OrgActor requester) {
        endpoints.delete(access.consoleOnly(platformSlug, organisationId, requester, ENDPOINTS), endpointId,
                requester);
    }

    @Operation(summary = "Send a test event to one endpoint", description = "Even a turned-off one. "
            + "Who may call: your SERVER client given WEBHOOKS, or a platform super user.")
    @ApiResponse(responseCode = "202", description = "Queued; the dispatcher sends it within seconds")
    @ApiResponse(responseCode = "429", description = "Too many test events; see `Retry-After`")
    @PostMapping("/endpoints/{endpointId}/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WebhookDeliveryResponse testEndpoint(@PathVariable String platformSlug,
                                                @PathVariable Long organisationId,
                                                @PathVariable Long endpointId,
                                                @AuthenticationPrincipal OrgActor requester) {
        Organisation organisation = access.writable(platformSlug, organisationId, ClientService.WEBHOOKS, requester);
        return deliveries.sendTest(organisation, endpoints.find(organisation, endpointId));
    }

    @Operation(summary = "List webhook deliveries", description = "Newest first, optionally only one status "
            + "or one endpoint. "
            + "Who may call: your SERVER client given WEBHOOKS, or any platform member.")
    @GetMapping("/deliveries")
    public PageResponse<WebhookDeliveryResponse> list(@PathVariable String platformSlug,
                                              @PathVariable Long organisationId,
                                              @AuthenticationPrincipal OrgActor requester,
                                              @RequestParam(required = false) WebhookStatus status,
                                              @RequestParam(required = false) Long endpointId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(deliveries.list(access.readable(platformSlug, organisationId, ClientService.WEBHOOKS, requester), status, endpointId, page, size));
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

    @Operation(summary = "Send a test event", description = "Posts a WEBHOOK_TEST event to each turned-on endpoint "
            + "to check its URL and signature checks. Who may call: your SERVER client given WEBHOOKS, or a platform super user.")
    @ApiResponse(responseCode = "202", description = "Queued; the dispatcher sends it within seconds")
    @ApiResponse(responseCode = "409", description = "The organisation has no turned-on webhook endpoint")
    @ApiResponse(responseCode = "429", description = "Too many test events; see `Retry-After`")
    @PostMapping("/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WebhookDeliveryResponse test(@PathVariable String platformSlug,
                                        @PathVariable Long organisationId,
                                        @AuthenticationPrincipal OrgActor requester) {
        return deliveries.sendTest(access.writable(platformSlug, organisationId, ClientService.WEBHOOKS, requester));
    }
}
