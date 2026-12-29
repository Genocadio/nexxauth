package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One payment as the system owner sees it, across every platform. Amounts are
 * in the currency's smallest unit; charges are null for BYOK payments and for
 * payments made before rates existed.
 *
 * @param provider         the integration that ran it ("mtn-momo", "sandbox")
 * @param sink             where the money landed
 * @param payer            the payer, partly hidden
 * @param feeRateBps       the platform's rate when it was created (300 = 3 %)
 * @param feeMinor         NexxPay's fee
 * @param providerFeeMinor what the provider charges NexxPay
 * @param marginMinor      NexxPay's share: fee less the provider's
 * @param netMinor         what NexxPay owes the organisation once it succeeded
 */
public record SystemPaymentResponse(Long id, Instant createdAt, @Nullable Instant completedAt,
                                    @Nullable String platformSlug, @Nullable String platformName,
                                    Long organisationId, String organisationName, PaymentMethod method,
                                    @Nullable String provider, PaymentMode mode, PaymentSink sink,
                                    long amountMinor, String currency, PaymentStatus status,
                                    @Nullable PaymentFailureCode failureCode, @Nullable String payer,
                                    @Nullable String reference, boolean sandbox, boolean needsReview,
                                    @Nullable Integer feeRateBps, @Nullable Long feeMinor,
                                    @Nullable Long providerFeeMinor, @Nullable Long marginMinor,
                                    @Nullable Long netMinor) {
}
