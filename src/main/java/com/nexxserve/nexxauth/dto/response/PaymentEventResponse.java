package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentStatus;

import java.time.Instant;

/** One step in a payment's history. */
public record PaymentEventResponse(PaymentStatus status, PaymentFailureCode failureCode, String message,
                                   PaymentEventSource source, Instant at) {
}
