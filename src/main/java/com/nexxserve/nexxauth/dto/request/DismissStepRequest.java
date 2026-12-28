package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;

/** Hides a recommended step for {@code days} (1 to 365; 30 when omitted). */
public record DismissStepRequest(
        @Nullable
        @Min(value = 1, message = "Dismiss for at least 1 day")
        @Max(value = 365, message = "Dismiss for at most 365 days")
        Integer days
) {
}
