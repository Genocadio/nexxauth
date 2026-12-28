package com.nexxserve.nexxauth.controller.system;

import com.nexxserve.nexxauth.dto.request.ChannelAccessRequest;
import com.nexxserve.nexxauth.dto.request.EnabledRequest;
import com.nexxserve.nexxauth.dto.response.PlatformServicesResponse;
import com.nexxserve.nexxauth.dto.response.SystemOverviewResponse;
import com.nexxserve.nexxauth.dto.response.SystemPlatformDetail;
import com.nexxserve.nexxauth.dto.response.SystemPlatformSummary;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.system.SystemPlatformService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The system owner's view of every platform, and the switches it holds over them. */
@RestController
@RequestMapping("/system")
public class SystemPlatformController {

    private final SystemPlatformService platforms;

    public SystemPlatformController(SystemPlatformService platforms) {
        this.platforms = platforms;
    }

    @GetMapping("/overview")
    public SystemOverviewResponse overview() {
        return platforms.overview();
    }

    @GetMapping("/platforms")
    public List<SystemPlatformSummary> list() {
        return platforms.list();
    }

    @GetMapping("/platforms/{slug}")
    public SystemPlatformDetail detail(@PathVariable String slug) {
        return platforms.detail(slug);
    }

    @PutMapping("/platforms/{slug}/services/{service}")
    public PlatformServicesResponse setService(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                               @PathVariable String slug, @PathVariable PlatformService service,
                                               @Valid @RequestBody EnabledRequest request) {
        return platforms.setService(owner, slug, service, request.enabled());
    }

    @PutMapping("/platforms/{slug}/super-user-two-step")
    public SystemPlatformDetail setSuperUserTwoStep(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                    @PathVariable String slug,
                                                    @Valid @RequestBody EnabledRequest request) {
        return platforms.setSuperUserTwoStep(owner, slug, request.enabled());
    }

    @PutMapping("/platforms/{slug}/notify-channels/{channel}")
    public PlatformServicesResponse setChannelAccess(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                     @PathVariable String slug, @PathVariable NotifyChannel channel,
                                                     @Valid @RequestBody ChannelAccessRequest request) {
        return platforms.setChannelAllowed(owner, slug, channel, request.allowed());
    }

    @PutMapping("/platforms/{slug}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setMemberEnabled(@AuthenticationPrincipal SystemOwnerPrincipal owner, @PathVariable String slug,
                                 @PathVariable Long userId, @Valid @RequestBody EnabledRequest request) {
        platforms.setMemberEnabled(owner, slug, userId, request.enabled());
    }

    @PutMapping("/platforms/{slug}/orgs/{organisationId}/clients/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setClientEnabled(@AuthenticationPrincipal SystemOwnerPrincipal owner, @PathVariable String slug,
                                 @PathVariable Long organisationId, @PathVariable Long clientId,
                                 @Valid @RequestBody EnabledRequest request) {
        platforms.setClientEnabled(owner, slug, organisationId, clientId, request.enabled());
    }

    @PostMapping("/platforms/{slug}/orgs/{organisationId}/rotate-key")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rotateKey(@AuthenticationPrincipal SystemOwnerPrincipal owner, @PathVariable String slug,
                          @PathVariable Long organisationId) {
        platforms.rotateKey(owner, slug, organisationId);
    }
}
