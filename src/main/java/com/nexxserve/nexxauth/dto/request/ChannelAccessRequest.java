package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotNull;

/** The system owner allowing a platform to use a NexxNotify channel, or withholding it. */
public record ChannelAccessRequest(@NotNull(message = "allowed is required") Boolean allowed) {
}
