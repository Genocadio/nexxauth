package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.NotifyChannel;

/**
 * One NexxNotify channel for a platform.
 *
 * @param allowed whether the system owner lets the platform use it
 * @param enabled whether the platform turned it on (within what is allowed)
 * @param usable  whether sends on it go out (service on, allowed and enabled)
 */
public record PlatformNotifyChannelResponse(NotifyChannel channel, boolean allowed, boolean enabled, boolean usable) {
}
