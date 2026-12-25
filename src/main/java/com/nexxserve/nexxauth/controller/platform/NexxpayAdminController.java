package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.service.payment.PaymentAccess;
import com.nexxserve.nexxauth.dto.request.UpdatePlatformPaymentMethodRequest;
import com.nexxserve.nexxauth.dto.response.NexxpayConfigResponse;
import com.nexxserve.nexxauth.dto.response.PlatformPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.payment.PlatformPaymentMethodService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * NexxPay for a platform: which of the operator's payment methods its tenants
 * may use, and whether they may bring their own provider keys. Members read;
 * super users change.
 */
@RestController
@RequestMapping("/{platformSlug}/services/nexxpay")
public class NexxpayAdminController {

    private final PlatformAccess platformAccess;
    private final PaymentAccess paymentAccess;
    private final PlatformPaymentMethodService methods;

    public NexxpayAdminController(PlatformAccess platformAccess, PaymentAccess paymentAccess,
                                  PlatformPaymentMethodService methods) {
        this.platformAccess = platformAccess;
        this.paymentAccess = paymentAccess;
        this.methods = methods;
    }

    @GetMapping("/config")
    public NexxpayConfigResponse config(@PathVariable String platformSlug,
                                        @AuthenticationPrincipal OrgActor requester) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        paymentAccess.requireSetupRead(platform, requester);
        return methods.config(platform);
    }

    @PutMapping("/methods/{method}")
    public PlatformPaymentMethodResponse update(@PathVariable String platformSlug,
                                                @PathVariable PaymentMethod method,
                                                @AuthenticationPrincipal OrgActor requester,
                                                @Valid @RequestBody UpdatePlatformPaymentMethodRequest request) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        paymentAccess.requireSetupWrite(platform, requester);
        return methods.update(platform, method, request, requester.auditName());
    }
}
