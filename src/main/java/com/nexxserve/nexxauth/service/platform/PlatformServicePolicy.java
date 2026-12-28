package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.response.PlatformNotifyChannelResponse;
import com.nexxserve.nexxauth.dto.response.PlatformServicesResponse;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformNotifyChannel;
import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.entity.PlatformServiceSetting;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.repository.PlatformNotifyChannelRepository;
import com.nexxserve.nexxauth.repository.PlatformServiceSettingRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which optional services and NexxNotify channels a platform may use. The
 * system owner switches services and allows channels; the platform turns
 * allowed channels on or off. Anything never touched is on, as it was before
 * the system owner existed. Every send and payment checks here first.
 */
@Service
public class PlatformServicePolicy {

    private final PlatformServiceSettingRepository services;
    private final PlatformNotifyChannelRepository channels;

    public PlatformServicePolicy(PlatformServiceSettingRepository services, PlatformNotifyChannelRepository channels) {
        this.services = services;
        this.channels = channels;
    }

    @Transactional(readOnly = true)
    public boolean serviceEnabled(Long platformId, PlatformService service) {
        return services.findByPlatformIdAndService(platformId, service)
                .map(PlatformServiceSetting::isEnabled).orElse(true);
    }

    /** Whether a send on {@code channel} may go out for the platform. */
    @Transactional(readOnly = true)
    public boolean channelUsable(Long platformId, NotifyChannel channel) {
        return serviceEnabled(platformId, PlatformService.NEXXNOTIFY)
                && channels.findByPlatformIdAndChannel(platformId, channel)
                        .map(PlatformNotifyChannel::usable).orElse(true);
    }

    /** Why the system owner's or the platform's own choices stop {@code channel}, or null when they do not. */
    @Transactional(readOnly = true)
    public @Nullable NotifyChannelBlock platformBlock(Long platformId, NotifyChannel channel) {
        if (!serviceEnabled(platformId, PlatformService.NEXXNOTIFY)) {
            return NotifyChannelBlock.NEXXNOTIFY_OFF_FOR_PLATFORM;
        }
        PlatformNotifyChannel row = channels.findByPlatformIdAndChannel(platformId, channel).orElse(null);
        if (row != null && !row.isAllowed()) {
            return NotifyChannelBlock.NOT_ALLOWED;
        }
        if (row != null && !row.isEnabled()) {
            return NotifyChannelBlock.OFF_FOR_PLATFORM;
        }
        return null;
    }

    /**
     * The platform's services and channels. {@code system} is what NexxNotify's
     * shared setup cannot send (see {@code NotifyChannelAvailability.system()}):
     * a channel there is reported as not ready, and not usable.
     */
    @Transactional(readOnly = true)
    public PlatformServicesResponse describe(Long platformId, Map<NotifyChannel, NotifyChannelBlock> system) {
        boolean notify = serviceEnabled(platformId, PlatformService.NEXXNOTIFY);
        Map<NotifyChannel, PlatformNotifyChannel> stored = channels.findByPlatformId(platformId).stream()
                .collect(Collectors.toMap(PlatformNotifyChannel::getChannel, Function.identity()));
        List<PlatformNotifyChannelResponse> list = Arrays.stream(NotifyChannel.values()).map(channel -> {
            PlatformNotifyChannel row = stored.get(channel);
            boolean allowed = row == null || row.isAllowed();
            boolean enabled = row == null || row.isEnabled();
            NotifyChannelBlock systemBlock = system.get(channel);
            NotifyChannelBlock blocked = !notify ? NotifyChannelBlock.NEXXNOTIFY_OFF_FOR_PLATFORM
                    : !allowed ? NotifyChannelBlock.NOT_ALLOWED
                    : !enabled ? NotifyChannelBlock.OFF_FOR_PLATFORM
                    : systemBlock;
            return new PlatformNotifyChannelResponse(channel, allowed, enabled, systemBlock == null,
                    blocked == null, systemBlock, blocked);
        }).toList();
        return new PlatformServicesResponse(notify, serviceEnabled(platformId, PlatformService.NEXXPAY), list);
    }

    /** The system owner switching a service for {@code platform}. */
    @Transactional
    public void setService(Platform platform, PlatformService service, boolean enabled) {
        PlatformServiceSetting row = services.findByPlatformIdAndService(platform.getId(), service)
                .orElseGet(() -> new PlatformServiceSetting(platform, service));
        row.setEnabled(enabled);
        services.save(row);
    }

    /** The system owner allowing or withholding a channel for {@code platform}. */
    @Transactional
    public void setChannelAllowed(Platform platform, NotifyChannel channel, boolean allowed) {
        PlatformNotifyChannel row = channelRow(platform, channel);
        row.setAllowed(allowed);
        channels.save(row);
    }

    /** The platform turning a channel on or off; only channels the system owner allows can be turned on. */
    @Transactional
    public void setChannelEnabled(Platform platform, NotifyChannel channel, boolean enabled) {
        PlatformNotifyChannel row = channelRow(platform, channel);
        if (enabled && !row.isAllowed()) {
            throw new ForbiddenException("The system owner has not allowed " + channel.apiName()
                    + " for this platform");
        }
        row.setEnabled(enabled);
        channels.save(row);
    }

    private PlatformNotifyChannel channelRow(Platform platform, NotifyChannel channel) {
        return channels.findByPlatformIdAndChannel(platform.getId(), channel)
                .orElseGet(() -> new PlatformNotifyChannel(platform, channel));
    }
}
