package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentStatus;

import java.time.Instant;

/** One step in a payment's history. */
public record PaymentEventResponse(PaymentStatus status, @Nullable PaymentFailureCode failureCode, @Nullable String message,
                                   PaymentEventSource source, Instant at) {
}
