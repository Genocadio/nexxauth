package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.dto.response.NexxnotifyStatusResponse;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/{platformSlug}/services/nexxnotify")
public class NexxnotifyStatusController {

    private final PlatformAccess platformAccess;
    private final NexxnotifyClient nexxnotifyClient;

    public NexxnotifyStatusController(PlatformAccess platformAccess, NexxnotifyClient nexxnotifyClient) {
        this.platformAccess = platformAccess;
        this.nexxnotifyClient = nexxnotifyClient;
    }

    /** Any member of the platform may see whether codes and links can be sent. */
    @PreAuthorize("hasRole('SUPER_USER') or hasRole('READ_ONLY')")
    @GetMapping("/status")
    public NexxnotifyStatusResponse status(@AuthenticationPrincipal AuthenticatedUser requester,
                                           @PathVariable String platformSlug) {
        platformAccess.requireMember(platformAccess.findPlatform(platformSlug), requester);
        boolean configured = nexxnotifyClient.isConfigured();
        boolean available = configured && nexxnotifyClient.isAvailable();
        return new NexxnotifyStatusResponse(configured, available);
    }
}
