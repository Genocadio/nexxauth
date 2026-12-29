package com.nexxserve.nexxauth.controller.system;

import com.nexxserve.nexxauth.dto.request.EnabledRequest;
import com.nexxserve.nexxauth.dto.request.PaymentCredentialsRequest;
import com.nexxserve.nexxauth.dto.response.PaymentKeysTestResponse;
import com.nexxserve.nexxauth.dto.response.SystemNexxpayResponse;
import com.nexxserve.nexxauth.dto.response.SystemPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.payment.NexxpayProviderAccounts;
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
 * NexxPay's own setup, for the system owner only: which payment methods are
 * offered to platforms, and NexxPay's provider keys for each (the fields the
 * method's provider asks for). Secret keys are write-only.
 */
@RestController
@RequestMapping("/system/services/nexxpay")
public class SystemNexxpayController {

    private final NexxpayProviderAccounts accounts;

    public SystemNexxpayController(NexxpayProviderAccounts accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/config")
    public SystemNexxpayResponse config() {
        return accounts.config();
    }

    /** Offers the method to platforms, or stops offering it. */
    @PutMapping("/methods/{method}")
    public SystemPaymentMethodResponse setOffered(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                  @PathVariable PaymentMethod method,
                                                  @Valid @RequestBody EnabledRequest request) {
        return accounts.setOffered(method, request.enabled(), owner.auditName());
    }

    /** Saves NexxPay's keys for the method; a field sent blank keeps its saved value. */
    @PutMapping("/methods/{method}/keys")
    public SystemPaymentMethodResponse setKeys(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                               @PathVariable PaymentMethod method,
                                               @Valid @RequestBody PaymentCredentialsRequest request) {
        return accounts.setKeys(method, request.credentials(), owner.auditName());
    }

    @DeleteMapping("/methods/{method}/keys")
    public SystemPaymentMethodResponse removeKeys(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                  @PathVariable PaymentMethod method) {
        return accounts.removeKeys(method, owner.auditName());
    }

    /** Asks the provider whether the saved keys work, without moving money. */
    @PostMapping("/methods/{method}/keys/test")
    public PaymentKeysTestResponse testKeys(@PathVariable PaymentMethod method) {
        return accounts.testKeys(method);
    }
}
