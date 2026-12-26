package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A NexxNotify provider account (global scope) the system owner adds or
 * changes. Secrets in {@code config} are sealed by NexxNotify and only ever
 * come back masked; a masked value sent back unchanged keeps the stored one.
 */
public record NotifyProfileRequest(
        @Nullable @Size(max = 64, message = "Profile id is not valid") String id,
        @NotNull(message = "Channel is required") NotifyChannel channel,
        @NotBlank(message = "Provider is required")
        @Pattern(regexp = "[a-z0-9_-]{1,40}", message = "Provider is not valid") String provider,
        @NotBlank(message = "Name is required") @Size(max = 100, message = "Name is too long") String name,
        @NotNull(message = "Config is required") @Size(max = 30, message = "Too many config entries")
        Map<String, String> config,
        boolean enabled,
        boolean isDefault
) {
}
