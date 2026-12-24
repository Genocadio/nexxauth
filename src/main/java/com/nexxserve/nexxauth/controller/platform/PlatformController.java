package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.request.CreatePlatformRequest;
import com.nexxserve.nexxauth.dto.response.PlatformResponse;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.platform.PlatformService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PlatformController {

    private final PlatformService platformService;

    public PlatformController(PlatformService platformService) {
        this.platformService = platformService;
    }

    /** Creates a platform; the signed-in account becomes its first super user. */
    @PostMapping("/platforms")
    @ResponseStatus(HttpStatus.CREATED)
    public PlatformResponse create(@AuthenticationPrincipal AuthenticatedUser requester,
                                   @Valid @RequestBody CreatePlatformRequest request) {
        return platformService.createPlatform(requester, request);
    }

    @GetMapping("/{slug}")
    public PlatformResponse getPlatform(@PathVariable String slug,
                                        @AuthenticationPrincipal AuthenticatedUser requester) {
        return platformService.getPlatform(slug, requester);
    }
}
