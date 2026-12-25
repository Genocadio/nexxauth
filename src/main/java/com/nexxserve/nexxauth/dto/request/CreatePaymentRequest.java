package com.nexxserve.nexxauth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.nexxserve.nexxauth.entity.PaymentMethod;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * A payment to collect. {@code amount} is in the currency's minor unit (RWF has
 * none: 1500 is RWF 1,500). {@code payer} is the payer's phone number in
 * international format for mobile money; card payments never take card
 * details here, the provider collects them.
 */
public record CreatePaymentRequest(
        @Schema(example = "MOMO")
        @NotNull PaymentMethod method,
        @Schema(description = "In the currency's minor unit; RWF has none, so 1500 is RWF 1,500", example = "1500")
        @NotNull @Positive @Max(1_000_000_000_000L) Long amount,
        @Schema(description = "ISO 4217 code", example = "RWF")
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
        @Schema(description = "Mobile money: the payer's phone in international format", example = "+250788123456")
        @Size(max = 255) String payer,
        @Schema(description = "Your own reference, returned in webhooks", example = "order-4711")
        @Size(max = 100) String reference,
        @Schema(example = "Order 4711")
        @Size(max = 255) String description) {
}
