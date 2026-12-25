package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import com.nexxserve.nexxauth.dto.response.ClientTypeResponse;
import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.ClientType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/** The client types and what each may do, so a console or tenant never has to guess. */
@RestController
@Tag(name = OpenApiConfig.CLIENTS)
public class ClientTypeController {

    @Operation(summary = "Client types and what they may do", description = "Whether each type has a "
            + "token, the services it may be given, and its defaults. Who may call: any platform member.")
    @GetMapping("/{slug}/client-types")
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY')")
    public List<ClientTypeResponse> list(@PathVariable String slug) {
        return Arrays.stream(ClientType.values()).map(ClientTypeController::describe).toList();
    }

    private static ClientTypeResponse describe(ClientType type) {
        return new ClientTypeResponse(type, authentication(type), ClientService.allowedFor(type),
                ClientService.defaultsFor(type), description(type));
    }

    private static String authentication(ClientType type) {
        return switch (type) {
            case WEB -> "NEVER";
            case SERVER -> "ALWAYS";
            case ANDROID, IOS -> "OPTIONAL";
        };
    }

    private static String description(ClientType type) {
        return switch (type) {
            case WEB -> "A web page: end-user sign-in, sign-up and verification only.";
            case ANDROID, IOS -> "A mobile app: end-user auth flows only. An optional token marks requests as "
                    + "coming from the app, but is public once shipped, so it grants no services.";
            case SERVER -> "The tenant's backend: holds a secret token and may be given users, payments, "
                    + "notifications and webhooks.";
        };
    }
}
