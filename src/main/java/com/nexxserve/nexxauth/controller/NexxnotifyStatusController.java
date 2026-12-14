package com.nexxserve.nexxauth.controller;

import com.nexxserve.nexxauth.service.NexxbotifyClient;
import com.nexxserve.nexxauth.service.PlatformAccess;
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
    private final NexxbotifyClient nexxbotifyClient;

    public NexxnotifyStatusController(PlatformAccess platformAccess, NexxbotifyClient nexxbotifyClient) {
        this.platformAccess = platformAccess;
        this.nexxbotifyClient = nexxbotifyClient;
    }

    @PreAuthorize("@platformAccess.canViewPlatform(#principal, #platformSlug)")
    @GetMapping("/status")
    public Map<String, Object> status(@AuthenticationPrincipal Object principal,
                                      @PathVariable String platformSlug) {
        platformAccess.findPlatform(platformSlug);
        boolean configured = nexxbotifyClient.isConfigured();
        boolean available = configured && nexxbotifyClient.isAvailable();
        return Map.of(
                "configured", configured,
                "available", available
        );
    }
}
