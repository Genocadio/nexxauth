package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.dto.response.NotificationDeliveryResponse;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.notify.NotificationDeliveryService;
import com.nexxserve.nexxauth.service.organisation.TenantBackendAccess;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The codes and links sent on an organisation's behalf, and how far each got.
 * Read by the tenant's backend (a SERVER client:
 * {@code GET /{slug}/organisations/notifications}) or a platform member from
 * the console; end users and app clients never can, since it lists addresses.
 */
@RestController
@Tag(name = OpenApiConfig.NOTIFICATIONS)
@RequestMapping("/{platformSlug}/organisations/{organisationId}/notifications")
public class OrganisationNotificationDeliveryController {

    private final TenantBackendAccess access;
    private final NotificationDeliveryService deliveries;

    public OrganisationNotificationDeliveryController(TenantBackendAccess access,
                                                      NotificationDeliveryService deliveries) {
        this.access = access;
        this.deliveries = deliveries;
    }

    @Operation(summary = "List sent notifications", description = "Verification codes and links sent to "
            + "your users, newest first, with SENT, DELIVERED or FAILED and the failure reason. "
            + "Who may call: your SERVER client given NOTIFICATIONS, or any platform member.")
    @GetMapping
    public PageResponse<NotificationDeliveryResponse> list(@PathVariable String platformSlug,
                                                   @PathVariable Long organisationId,
                                                   @AuthenticationPrincipal OrgActor requester,
                                                   @RequestParam(required = false) NotificationStatus status,
                                                   @RequestParam(required = false) VerificationChannel channel,
                                                   @RequestParam(required = false) VerificationPurpose purpose,
                                                   @RequestParam(required = false) String recipient,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        Organisation organisation = readable(platformSlug, organisationId, requester);
        String normalized = recipient == null || recipient.isBlank() ? null
                : OrgVerificationCodes.normalize(OrgVerificationCodes.detectChannel(recipient), recipient);
        return PageResponse.of(deliveries.list(organisation,
                new NotificationDeliveryService.Filter(status, channel, purpose, normalized), page, size));
    }

    @Operation(summary = "Get a sent notification", description = "Who may call: your SERVER client given NOTIFICATIONS, or any platform member.")
    @GetMapping("/{notificationId}")
    public NotificationDeliveryResponse get(@PathVariable String platformSlug,
                                            @PathVariable Long organisationId,
                                            @PathVariable Long notificationId,
                                            @AuthenticationPrincipal OrgActor requester) {
        return deliveries.get(readable(platformSlug, organisationId, requester), notificationId);
    }

    private Organisation readable(String platformSlug, Long organisationId, OrgActor requester) {
        return access.readable(platformSlug, organisationId, ClientService.NOTIFICATIONS, requester);
    }
}
