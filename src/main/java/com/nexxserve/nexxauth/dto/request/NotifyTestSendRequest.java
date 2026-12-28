package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * A test message through NexxNotify's global setup, to check a provider works.
 * With {@code profileId} it goes through that saved provider, enabled or not,
 * before its channel is turned on; without, through the one a real send uses.
 */
public record NotifyTestSendRequest(
        @NotNull(message = "Channel is required") NotifyChannel channel,
        @Nullable @Size(max = 64, message = "Profile id is too long") String profileId,
        @NotBlank(message = "Recipient is required") @Size(max = 254, message = "Recipient is too long") String to,
        @Nullable @Size(max = 200, message = "Subject is too long") String subject,
        @Nullable @Size(max = 2000, message = "Body is too long") String body
) {
}
