package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentMethod;

/**
 * A live integration with one payment provider (MTN MoMo, Airtel Money, a card
 * processor). Each is a Spring bean; {@link PaymentGateway} routes a payment to
 * the provider for its method. Until one is registered, live payments with that
 * method fail with {@code METHOD_UNAVAILABLE}.
 *
 * <p>Answers are translated into {@link ProviderResult}s: tenants only ever see
 * NexxPay's statuses and failure codes, never the provider's API.
 */
public interface PaymentProvider {

    PaymentMethod method();

    /**
     * Starts collecting {@code payment}. Mobile money usually answers
     * {@code PENDING} (the payer still has to approve the prompt).
     *
     * <p>Throw only when the outcome is unknown (a timeout, a 5xx): the payment
     * then stays pending and {@link #check} finds out what happened. A clear
     * refusal is a {@code FAILED} result, not an exception.
     */
    ProviderResult charge(Payment payment, ProviderCredentials credentials);

    /**
     * Asks the provider where a pending payment stands. NexxPay calls this on a
     * backoff schedule, so payments settle even with providers that never call
     * back. Answer {@code PENDING} while it is undecided.
     */
    ProviderResult check(Payment payment, ProviderCredentials credentials);
}
