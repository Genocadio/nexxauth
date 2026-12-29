package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.dto.response.PaymentProviderField;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A live integration with one payment provider (MTN MoMo, Airtel Money, a card
 * processor). Each is a Spring bean; {@link PaymentGateway} routes a payment to
 * the provider for its method. Until one is registered, live payments with that
 * method fail with {@code METHOD_UNAVAILABLE}.
 *
 * <p>A provider owns nothing tenants see. Answers are translated into
 * {@link ProviderResult}s (NexxPay's statuses and failure codes), and the keys
 * it needs are described by {@link #fields()}: consoles ask for exactly those,
 * and {@link ProviderCredentialRules} checks them before they are saved. The
 * provider always reads its keys from {@link ProviderCredentials#values()},
 * whether they are the operator's ({@code MANAGED}) or the tenant's
 * ({@code BYOK}); it never reads settings of its own.
 */
public interface PaymentProvider {

    PaymentMethod method();

    /** A stable id, such as {@code mtn-momo}. */
    String id();

    /** What to call it on screen, such as "MTN MoMo". */
    String name();

    /** The keys it needs, in the order to ask for them. */
    List<PaymentProviderField> fields();

    /**
     * The reference to send the provider for this payment, chosen before the
     * call and saved with the payment, so a call that times out can still be
     * looked up. Null when the provider assigns its own in {@link #charge}.
     */
    default @Nullable String newReference(Payment payment) {
        return null;
    }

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

    /**
     * Whether these keys are accepted by the provider, without moving money
     * (for example by getting an access token). Null when they work, otherwise
     * a sentence saying what is wrong.
     */
    @Nullable String test(ProviderCredentials credentials);
}
