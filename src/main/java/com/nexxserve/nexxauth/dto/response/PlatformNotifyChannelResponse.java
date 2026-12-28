package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import org.jspecify.annotations.Nullable;

/**
 * One NexxNotify channel for a platform.
 *
 * @param allowed      whether the system owner lets the platform use it
 * @param enabled      whether the platform turned it on (within what is allowed)
 * @param systemReady  whether NexxNotify's shared setup can send it (on, with a provider)
 * @param usable       whether sends on it go out (service on, allowed, enabled and ready)
 * @param systemBlock  why NexxNotify's shared setup cannot send it, when it cannot
 * @param blocked      the first reason sends on it do not go out, when they do not
 */
public record PlatformNotifyChannelResponse(NotifyChannel channel, boolean allowed, boolean enabled,
                                            boolean systemReady, boolean usable,
                                            @Nullable NotifyChannelBlock systemBlock,
                                            @Nullable NotifyChannelBlock blocked) {
}
