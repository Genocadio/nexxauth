package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import java.util.EnumMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

/**
 * Whether each NexxNotify channel can actually send, and if not why, so the
 * console only offers what works and the API refuses the same. A channel sends
 * when NexxNotify is set up and answers, the system owner allows it for the
 * platform, the platform has it on, and NexxNotify has it on with a provider.
 * A missing entry (null) in the maps returned means the channel can send.
 */
@Service
public class NotifyChannelAvailability {

    private static final Logger log = LoggerFactory.getLogger(NotifyChannelAvailability.class);

    private final NexxnotifyAdminApi nexxnotify;
    private final PlatformServicePolicy policy;

    public NotifyChannelAvailability(NexxnotifyAdminApi nexxnotify, PlatformServicePolicy policy) {
        this.nexxnotify = nexxnotify;
        this.policy = policy;
    }

    /** What NexxNotify's shared setup can send, before any platform's choices. */
    public Map<NotifyChannel, NotifyChannelBlock> system() {
        return remote(null);
    }

    /** Whether {@code channel} can send in NexxNotify's shared setup. */
    public boolean systemCanSend(NotifyChannel channel) {
        return !system().containsKey(channel);
    }

    /** What an organisation can send: its platform's choices, then NexxNotify's state for it. */
    public Map<NotifyChannel, NotifyChannelBlock> forOrganisation(Organisation organisation) {
        Long platformId = organisation.getPlatform().getId();
        Map<NotifyChannel, NotifyChannelBlock> blocks = new EnumMap<>(NotifyChannel.class);
        if (!nexxnotify.configured()) {
            return all(NotifyChannelBlock.NEXXNOTIFY_NOT_CONFIGURED);
        }
        if (!policy.serviceEnabled(platformId, PlatformService.NEXXNOTIFY)) {
            return all(NotifyChannelBlock.NEXXNOTIFY_OFF_FOR_PLATFORM);
        }
        for (NotifyChannel channel : NotifyChannel.values()) {
            NotifyChannelBlock platformBlock = policy.platformBlock(platformId, channel);
            if (platformBlock != null) {
                blocks.put(channel, platformBlock);
            }
        }
        if (blocks.size() < NotifyChannel.values().length) {
            Map<NotifyChannel, NotifyChannelBlock> remote = remote(String.valueOf(organisation.getId()));
            remote.forEach(blocks::putIfAbsent);
        }
        return blocks;
    }

    /** Whether an organisation can send on {@code channel}. */
    public boolean canSend(Organisation organisation, NotifyChannel channel) {
        return !forOrganisation(organisation).containsKey(channel);
    }

    private Map<NotifyChannel, NotifyChannelBlock> remote(@Nullable String tenantId) {
        if (!nexxnotify.configured()) {
            return all(NotifyChannelBlock.NEXXNOTIFY_NOT_CONFIGURED);
        }
        Map<NotifyChannel, Boolean> states;
        try {
            states = nexxnotify.channelStates(tenantId);
        } catch (RestClientException e) {
            log.warn("NexxNotify channel states unavailable: {}", e.getMessage());
            return all(NotifyChannelBlock.NEXXNOTIFY_UNREACHABLE);
        }
        Map<NotifyChannel, NotifyChannelBlock> blocks = new EnumMap<>(NotifyChannel.class);
        states.forEach((channel, on) -> {
            if (!on) {
                blocks.put(channel, NotifyChannelBlock.NOT_SET_UP);
            }
        });
        return blocks;
    }

    private static Map<NotifyChannel, NotifyChannelBlock> all(NotifyChannelBlock block) {
        Map<NotifyChannel, NotifyChannelBlock> blocks = new EnumMap<>(NotifyChannel.class);
        for (NotifyChannel channel : NotifyChannel.values()) {
            blocks.put(channel, block);
        }
        return blocks;
    }
}
