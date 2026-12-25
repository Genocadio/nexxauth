package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.response.DocumentationContextResponse;
import com.nexxserve.nexxauth.service.platform.DocumentationContextService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public endpoint serving organisation configuration for context-aware API docs.
 * No authentication required — anyone with the URL can read docs context.
 */
@RestController
@RequestMapping("/{slug}/organisations/{organisationId}/docs")
public class DocumentationContextController {

    private final DocumentationContextService documentationContextService;
    private final PlatformAccess platformAccess;

    public DocumentationContextController(DocumentationContextService documentationContextService,
                                          PlatformAccess platformAccess) {
        this.documentationContextService = documentationContextService;
        this.platformAccess = platformAccess;
    }

    @GetMapping("/context")
    public DocumentationContextResponse context(@PathVariable String slug,
                                                @PathVariable Long organisationId) {
        return documentationContextService.context(platformAccess.findPlatform(slug), organisationId);
    }
}
