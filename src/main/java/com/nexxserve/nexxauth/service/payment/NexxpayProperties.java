package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Operator settings for NexxPay ({@code app.nexxpay.*}). A payment method
 * reaches platforms and tenants only when the operator lists it here.
 *
 * @param enabled        NexxPay is offered at all
 * @param sandbox        payments are simulated; live provider integrations come later
 * @param methods        methods the operator has provider accounts for
 * @param currencies     ISO 4217 codes payments may use
 * @param pendingTimeout how long a payment may stay pending before it expires
 */
@ConfigurationProperties("app.nexxpay")
public record NexxpayProperties(boolean enabled, boolean sandbox, Set<PaymentMethod> methods,
                                List<String> currencies, Duration pendingTimeout) {

    public NexxpayProperties {
        methods = methods == null ? Set.of() : Set.copyOf(methods);
        currencies = currencies == null || currencies.isEmpty() ? List.of("RWF") : List.copyOf(currencies);
        pendingTimeout = pendingTimeout == null ? Duration.ofMinutes(15) : pendingTimeout;
    }

    /** The operator offers this method. */
    public boolean offers(PaymentMethod method) {
        return enabled && methods.contains(method);
    }
}
