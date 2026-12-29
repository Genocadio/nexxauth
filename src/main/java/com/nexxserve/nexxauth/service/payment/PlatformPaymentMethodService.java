package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.request.UpdatePlatformPaymentMethodRequest;
import com.nexxserve.nexxauth.dto.response.NexxpayConfigResponse;
import com.nexxserve.nexxauth.dto.response.PlatformPaymentMethodResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformPaymentMethod;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.repository.PlatformPaymentMethodRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A platform's payment methods: which of the operator's methods its tenants
 * may use, and whether they may bring their own provider keys.
 */
@Service
public class PlatformPaymentMethodService {

    private final PlatformPaymentMethodRepository repository;
    private final NexxpayProperties properties;
    private final AuthAuditService audit;
    private final NexxpayProviderAccounts accounts;
    private final PaymentRates rates;

    public PlatformPaymentMethodService(PlatformPaymentMethodRepository repository, NexxpayProperties properties,
                                        AuthAuditService audit, NexxpayProviderAccounts accounts,
                                        PaymentRates rates) {
        this.accounts = accounts;
        this.rates = rates;
        this.repository = repository;
        this.properties = properties;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public NexxpayConfigResponse config(Platform platform) {
        Map<PaymentMethod, PlatformPaymentMethodResponse> methods = methodsOf(platform.getId());
        return new NexxpayConfigResponse(properties.enabled(), properties.sandbox(), properties.currencies(),
                Arrays.stream(PaymentMethod.values()).map(methods::get).toList());
    }

    /** Every method for the platform; a method never configured is off. */
    @Transactional(readOnly = true)
    public Map<PaymentMethod, PlatformPaymentMethodResponse> methodsOf(Long platformId) {
        Map<PaymentMethod, PlatformPaymentMethod> rows = repository.findByPlatformId(platformId).stream()
                .collect(Collectors.toMap(PlatformPaymentMethod::getMethod, Function.identity()));
        return Arrays.stream(PaymentMethod.values())
                .collect(Collectors.toMap(Function.identity(), method -> view(platformId, method, rows.get(method))));
    }

    @Transactional
    public PlatformPaymentMethodResponse update(Platform platform, PaymentMethod method,
                                                UpdatePlatformPaymentMethodRequest request, String actor) {
        if (request.enabled() && !accounts.offers(method)) {
            throw new ConflictException(method + " is not offered by NexxPay yet");
        }
        PlatformPaymentMethod row = repository.findByPlatformIdAndMethod(platform.getId(), method)
                .orElseGet(() -> new PlatformPaymentMethod(platform, method));
        row.setEnabled(request.enabled());
        row.setAllowByok(request.allowByok());
        repository.save(row);
        audit.logPlatform(LogLevel.INFO, LogCategory.PAYMENTS, AuthAuditService.PAYMENT_METHOD_CHANGED, actor,
                platform, "method=" + method + " enabled=" + row.isEnabled() + " allowByok=" + row.isAllowByok());
        return view(platform.getId(), method, row);
    }

    /**
     * A method the operator stopped offering reads as off, whatever was saved.
     * The rate is shown, never taken: only the system owner sets it.
     */
    private PlatformPaymentMethodResponse view(Long platformId, PaymentMethod method, PlatformPaymentMethod row) {
        boolean offered = accounts.offers(method);
        return new PlatformPaymentMethodResponse(method, offered,
                offered && row != null && row.isEnabled(), row != null && row.isAllowByok(),
                rates.rateFor(platformId, method).rateBps());
    }
}
