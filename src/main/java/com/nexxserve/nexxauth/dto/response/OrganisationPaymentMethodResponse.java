package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;

import java.time.Instant;

/**
 * One payment method as a tenant sees it. Credentials are never returned,
 * only whether they are set.
 *
 * @param available    offered by the operator and enabled by the platform
 * @param byokAllowed  the platform lets tenants bring their own keys for it
 * @param ready        payments with this method can be created now
 */
public record OrganisationPaymentMethodResponse(PaymentMethod method, boolean available, boolean byokAllowed,
                                                boolean enabled, PaymentMode mode, boolean credentialsSet,
                                                @Nullable Instant credentialsUpdatedAt, boolean ready) {
}
