package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.request.EnabledRequest;
import com.nexxserve.nexxauth.dto.response.PlatformServicesResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A platform's view of the services the system owner left on for it, and its
 * own switches for the NexxNotify channels it is allowed. The shared
 * NexxNotify setup (providers, global channels) is the system owner's.
 */
@RestController
@RequestMapping("/{platformSlug}/services")
public class PlatformServicesController {

    private final PlatformAccess platformAccess;
    private final PlatformServicePolicy policy;
    private final AuthAuditService audit;
    private final NotifyChannelAvailability availability;

    public PlatformServicesController(PlatformAccess platformAccess, PlatformServicePolicy policy,
                                      AuthAuditService audit, NotifyChannelAvailability availability) {
        this.platformAccess = platformAccess;
        this.policy = policy;
        this.audit = audit;
        this.availability = availability;
    }

    @GetMapping
    public PlatformServicesResponse services(@PathVariable String platformSlug,
                                             @AuthenticationPrincipal AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        platformAccess.requireMember(platform, requester);
        return policy.describe(platform.getId(), availability.system());
    }

    /** Turns an allowed channel on or off for every organisation of the platform. */
    @PutMapping("/nexxnotify/channels/{channel}")
    public PlatformServicesResponse setChannel(@PathVariable String platformSlug, @PathVariable NotifyChannel channel,
                                               @AuthenticationPrincipal AuthenticatedUser requester,
                                               @Valid @RequestBody EnabledRequest request) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        platformAccess.requireSuperUser(platform, requester);
        policy.setChannelEnabled(platform, channel, request.enabled());
        audit.logPlatform(LogLevel.INFO, LogCategory.CONFIG, AuthAuditService.NOTIFY_CHANNEL_CHANGED,
                requester.email(), platform, channel.apiName() + (request.enabled() ? " on" : " off"));
        return policy.describe(platform.getId(), availability.system());
    }
}
