package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import org.jspecify.annotations.Nullable;

/**
 * Whether an organisation can send on one NexxNotify channel.
 *
 * @param usable  whether a send on it goes out now
 * @param blocked the first reason it does not, when it does not
 */
public record NotifyChannelAvailabilityResponse(NotifyChannel channel, boolean usable,
                                                @Nullable NotifyChannelBlock blocked) {
}
