package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A test message through NexxNotify's global setup, to check a provider works. */
public record NotifyTestSendRequest(
        @NotNull(message = "Channel is required") NotifyChannel channel,
        @NotBlank(message = "Recipient is required") @Size(max = 254, message = "Recipient is too long") String to,
        @Nullable @Size(max = 200, message = "Subject is too long") String subject,
        @Nullable @Size(max = 2000, message = "Body is too long") String body
) {
}
