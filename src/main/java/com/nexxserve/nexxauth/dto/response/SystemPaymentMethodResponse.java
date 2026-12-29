package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One payment method as the system owner sets it up.
 *
 * @param provider       the integration that runs it; null while none exists
 * @param offered        the owner offers it to platforms
 * @param live           platforms can turn it on now (NexxPay is on, and it has a provider or runs in sandbox)
 * @param keys           NexxPay's own keys for it, as the provider asks for them
 * @param keysUpdatedAt  when the keys were last saved
 * @param ready          payments through NexxPay's account ({@code MANAGED}) can run now
 * @param providerRateBps what the provider charges NexxPay, in basis points (250 = 2.5 %)
 * @param defaultRateBps  what a platform pays unless the owner gives it its own rate
 */
public record SystemPaymentMethodResponse(PaymentMethod method, @Nullable PaymentProviderResponse provider,
                                          boolean offered, boolean live, List<PaymentKeyState> keys,
                                          @Nullable Instant keysUpdatedAt, boolean ready, int providerRateBps,
                                          int defaultRateBps) {
}
