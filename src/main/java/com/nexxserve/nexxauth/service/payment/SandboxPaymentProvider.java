package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;

import java.util.UUID;

/**
 * Simulated payments for sandbox mode, chosen by the payer's last digits so
 * tenants can test every path:
 * <ul>
 *   <li>{@code 0000}: declined at once ({@code DECLINED})</li>
 *   <li>{@code 1111}: pending, then succeeds at the first status check</li>
 *   <li>{@code 2222}: pending forever, until it expires</li>
 *   <li>anything else: succeeds at once</li>
 * </ul>
 */
final class SandboxPaymentProvider {

    static final String DECLINING_PAYER_SUFFIX = "0000";
    static final String SLOW_PAYER_SUFFIX = "1111";
    static final String SILENT_PAYER_SUFFIX = "2222";

    ProviderResult charge(Payment payment) {
        String reference = "sbx_" + UUID.randomUUID().toString().replace("-", "");
        if (payerEndsWith(payment, DECLINING_PAYER_SUFFIX)) {
            return ProviderResult.failed(reference, PaymentFailureCode.DECLINED);
        }
        if (payerEndsWith(payment, SLOW_PAYER_SUFFIX) || payerEndsWith(payment, SILENT_PAYER_SUFFIX)) {
            return ProviderResult.pending(reference);
        }
        return ProviderResult.succeeded(reference);
    }

    ProviderResult check(Payment payment) {
        if (payerEndsWith(payment, SLOW_PAYER_SUFFIX)) {
            return ProviderResult.succeeded(payment.getProviderReference());
        }
        return ProviderResult.pending(payment.getProviderReference());
    }

    private static boolean payerEndsWith(Payment payment, String suffix) {
        return payment.getPayer() != null && payment.getPayer().endsWith(suffix);
    }
}
