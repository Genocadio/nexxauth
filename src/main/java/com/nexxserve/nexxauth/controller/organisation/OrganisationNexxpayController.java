package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.service.payment.PaymentAccess;
import com.nexxserve.nexxauth.dto.request.PaymentCredentialsRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationPaymentMethodRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationPaymentMethodResponse;
import com.nexxserve.nexxauth.dto.response.PaymentKeysTestResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationPaymentsConfigResponse;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;
import com.nexxserve.nexxauth.service.payment.OrganisationPaymentMethodService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A tenant's NexxPay setup: per method on or off, NexxPay-managed or its own
 * provider keys (BYOK). Credentials are write-only. Console only: members
 * read, super users change.
 */
@RestController
@RequestMapping("/{platformSlug}/organisations/{organisationId}/nexxpay")
public class OrganisationNexxpayController {

    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final PaymentAccess paymentAccess;
    private final OrganisationPaymentMethodService methods;

    public OrganisationNexxpayController(PlatformAccess platformAccess, OrganisationAccess organisationAccess,
                                         PaymentAccess paymentAccess, OrganisationPaymentMethodService methods) {
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.paymentAccess = paymentAccess;
        this.methods = methods;
    }

    @GetMapping("/config")
    public OrganisationPaymentsConfigResponse config(@PathVariable String platformSlug,
                                                     @PathVariable Long organisationId,
                                                     @AuthenticationPrincipal OrgActor requester) {
        return methods.config(resolve(platformSlug, organisationId, requester, false));
    }

    @PutMapping("/methods/{method}")
    public OrganisationPaymentMethodResponse update(@PathVariable String platformSlug,
                                                    @PathVariable Long organisationId,
                                                    @PathVariable PaymentMethod method,
                                                    @AuthenticationPrincipal OrgActor requester,
                                                    @Valid @RequestBody UpdateOrganisationPaymentMethodRequest request) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        return methods.update(organisation, method, request, requester.auditName());
    }

    @PutMapping("/methods/{method}/credentials")
    public OrganisationPaymentMethodResponse setCredentials(@PathVariable String platformSlug,
                                                            @PathVariable Long organisationId,
                                                            @PathVariable PaymentMethod method,
                                                            @AuthenticationPrincipal OrgActor requester,
                                                            @Valid @RequestBody PaymentCredentialsRequest request) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        return methods.setCredentials(organisation, method, request.credentials(),
                requester.auditName());
    }

    /** Asks the provider whether the saved keys work, without moving money. */
    @PostMapping("/methods/{method}/credentials/test")
    public PaymentKeysTestResponse testCredentials(@PathVariable String platformSlug,
                                                   @PathVariable Long organisationId,
                                                   @PathVariable PaymentMethod method,
                                                   @AuthenticationPrincipal OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        return methods.testCredentials(organisation, method);
    }

    @DeleteMapping("/methods/{method}/credentials")
    public OrganisationPaymentMethodResponse removeCredentials(@PathVariable String platformSlug,
                                                               @PathVariable Long organisationId,
                                                               @PathVariable PaymentMethod method,
                                                               @AuthenticationPrincipal OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        return methods.removeCredentials(organisation, method, requester.auditName());
    }

    private Organisation resolve(String platformSlug, Long organisationId, OrgActor requester, boolean write) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        if (write) {
            paymentAccess.requireSetupWrite(platform, requester);
        } else {
            paymentAccess.requireSetupRead(platform, requester);
        }
        return organisation;
    }
}
