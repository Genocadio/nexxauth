package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;

import java.time.Instant;

/**
 * One code or link sent on the organisation's behalf. {@code SENT} means the
 * provider accepted it; many providers never confirm delivery, so it may stay
 * {@code SENT}. {@code DELIVERED} is only reported when a provider confirms it;
 * {@code completedAt} is when it became {@code DELIVERED} or {@code FAILED}.
 */
public record NotificationDeliveryResponse(Long id, VerificationPurpose purpose, VerificationChannel channel,
                                           VerificationDelivery delivery, String recipient,
                                           NotificationStatus status, @Nullable NotificationFailureCode failureCode,
                                           @Nullable String failureReason, Instant createdAt, Instant updatedAt,
                                           @Nullable Instant completedAt) {
}
