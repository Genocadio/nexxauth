package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import com.nexxserve.nexxauth.entity.PaymentMode;
import com.nexxserve.nexxauth.entity.PaymentStatus;

import java.time.Instant;

/**
 * A payment; {@code amount} is in the currency's minor unit. While
 * {@code status} is PENDING, poll it (or wait for the webhook); once it is
 * SUCCEEDED, FAILED or EXPIRED it never changes, and {@code failureCode} with
 * {@code failureReason} say why it did not succeed. {@code needsReview} means
 * the provider reported success after the payment had ended: money may have
 * moved, so refund or reconcile it. Nothing here names or quotes the provider.
 */
public record PaymentResponse(Long id, PaymentMethod method, PaymentMode mode, long amount, String currency,
                              PaymentStatus status, PaymentFailureCode failureCode, String failureReason,
                              boolean needsReview,
                              String payer, String reference, String description, boolean sandbox,
                              String requestedBy, Instant createdAt, Instant updatedAt, Instant completedAt) {
}
