package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/{platformSlug}/services/nexxnotify")
public class NexxnotifyStatusController {

    private final PlatformAccess platformAccess;
    private final NexxnotifyClient nexxnotifyClient;

    public NexxnotifyStatusController(PlatformAccess platformAccess, NexxnotifyClient nexxnotifyClient) {
        this.platformAccess = platformAccess;
        this.nexxnotifyClient = nexxnotifyClient;
    }

    @PreAuthorize("@platformAccess.canViewPlatform(#principal, #platformSlug)")
    @GetMapping("/status")
    public Map<String, Object> status(@AuthenticationPrincipal Object principal,
                                      @PathVariable String platformSlug) {
        platformAccess.findPlatform(platformSlug);
        boolean configured = nexxnotifyClient.isConfigured();
        boolean available = configured && nexxnotifyClient.isAvailable();
        return Map.of(
                "configured", configured,
                "available", available
        );
    }
}
