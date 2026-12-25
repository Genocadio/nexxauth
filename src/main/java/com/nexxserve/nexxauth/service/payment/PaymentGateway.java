package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Routes a payment to the sandbox, or to the live provider for its method. A
 * sandbox payment is always handled by the sandbox, even after the operator
 * goes live, so it can never become a real charge.
 */
@Component
public class PaymentGateway {

    private final SandboxPaymentProvider sandbox = new SandboxPaymentProvider();
    private final Map<PaymentMethod, PaymentProvider> providers = new EnumMap<>(PaymentMethod.class);

    public PaymentGateway(ObjectProvider<PaymentProvider> providers) {
        providers.orderedStream().forEach(provider -> {
            if (this.providers.putIfAbsent(provider.method(), provider) != null) {
                throw new IllegalStateException("Two payment providers for " + provider.method());
            }
        });
    }

    public ProviderResult charge(Payment payment, ProviderCredentials credentials) {
        if (payment.isSandbox()) {
            return sandbox.charge(payment);
        }
        PaymentProvider provider = providers.get(payment.getMethod());
        if (provider == null) {
            return ProviderResult.failed(null, PaymentFailureCode.METHOD_UNAVAILABLE);
        }
        return provider.charge(payment, credentials);
    }

    public ProviderResult check(Payment payment, ProviderCredentials credentials) {
        if (payment.isSandbox()) {
            return sandbox.check(payment);
        }
        PaymentProvider provider = providers.get(payment.getMethod());
        if (provider == null) {
            return ProviderResult.failed(payment.getProviderReference(), PaymentFailureCode.METHOD_UNAVAILABLE);
        }
        return provider.check(payment, credentials);
    }
}
