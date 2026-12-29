package com.nexxserve.nexxauth.service.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Deployment settings for NexxPay ({@code app.nexxpay.*}). Which payment
 * methods are offered, and NexxPay's own provider keys, are set by the system
 * owner in the console ({@link NexxpayProviderAccounts}).
 *
 * @param enabled        NexxPay is offered at all
 * @param sandbox        every payment is simulated; no provider is called
 * @param currencies     ISO 4217 codes payments may use
 * @param pendingTimeout how long a payment may stay pending before it expires
 */
@ConfigurationProperties("app.nexxpay")
public record NexxpayProperties(boolean enabled, boolean sandbox, List<String> currencies,
                                Duration pendingTimeout) {

    public NexxpayProperties {
        currencies = currencies == null || currencies.isEmpty() ? List.of("RWF") : List.copyOf(currencies);
        pendingTimeout = pendingTimeout == null ? Duration.ofMinutes(15) : pendingTimeout;
    }

}
