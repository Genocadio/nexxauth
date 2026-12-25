package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** How a payment flagged for review was settled, e.g. "Refunded via MoMo ref 1234". */
public record ResolvePaymentReviewRequest(@NotBlank @Size(max = 200) String note) {
}
