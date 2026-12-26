package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** What the system owner left switched on for a platform, and its NexxNotify channels. */
public record PlatformServicesResponse(boolean nexxnotifyEnabled, boolean nexxpayEnabled,
                                       List<PlatformNotifyChannelResponse> notifyChannels) {
}
