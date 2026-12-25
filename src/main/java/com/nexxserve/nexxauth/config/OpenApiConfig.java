package com.nexxserve.nexxauth.config;

import com.nexxserve.nexxauth.exception.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * The OpenAPI description served at {@code /v3/api-docs}: the contract tenants
 * build against and the source the console's API types are generated from.
 * Two ways in: a bearer token (a console or organisation user's access token,
 * or a client token), and a client's {@code X-Client-Id} alongside its token.
 * Every operation lists the common errors, all with the {@link ErrorResponse} body.
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "bearer";
    static final String CLIENT_ID = "clientId";
    static final String ERROR_SCHEMA = "ErrorResponse";

    public static final String PAYMENTS = "Payments";
    public static final String CLIENTS = "Clients";
    public static final String WEBHOOKS = "Webhooks";
    public static final String NOTIFICATIONS = "Notifications";

    /** Errors any operation can answer, with what they mean here. */
    private static final Map<String, String> COMMON_ERRORS = Map.of(
            "400", "The request is invalid. `message` says why; `fieldErrors` names each bad field.",
            "401", "No valid token, or an unknown or disabled client.",
            "403", "Signed in, but not allowed: see who may call this operation.",
            "404", "No such platform, organisation or record, or it belongs to another tenant.");

    @Bean
    OpenAPI nexxauthOpenApi() {
        Components components = new Components()
                .addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                        .scheme("bearer").bearerFormat("JWT"))
                .addSecuritySchemes(CLIENT_ID, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER).name("X-Client-Id")
                        .description("A client's id; send its token as the bearer token"));
        ModelConverters.getInstance().readAll(ErrorResponse.class).forEach(components::addSchemas);
        return new OpenAPI()
                .info(new Info().title("Nexxauth API").version("v1")
                        .description("Multi-tenant authentication, notifications and payments. "
                                + "Organisation endpoints take the organisation from the path for console "
                                + "users, and from the client (`X-Client-Id`) for a tenant's own apps."))
                .components(components)
                .addTagsItem(new Tag().name(PAYMENTS).description("Collect money from your users. Called by "
                        + "your backend (a SERVER client given PAYMENTS) or a platform super user."))
                .addTagsItem(new Tag().name(CLIENTS).description("The apps that talk to an organisation, and "
                        + "what each may do. Managed by platform super users; read by platform members."))
                .addTagsItem(new Tag().name(WEBHOOKS).description("Events nexxauth posts to your receiver, "
                        + "and their delivery records."))
                .addTagsItem(new Tag().name(NOTIFICATIONS).description("Codes and links sent to your users, "
                        + "and whether they arrived."))
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .addSecurityItem(new SecurityRequirement().addList(BEARER).addList(CLIENT_ID));
    }

    /** Adds the common errors to every operation, and the error body to every error it lists. */
    @Bean
    OperationCustomizer commonErrors() {
        return (operation, handlerMethod) -> {
            ApiResponses responses = operation.getResponses();
            COMMON_ERRORS.forEach((code, description) ->
                    responses.putIfAbsent(code, new ApiResponse().description(description)));
            responses.forEach((code, response) -> {
                if (code.startsWith("4") || code.startsWith("5")) {
                    response.setContent(errorContent());
                }
            });
            return operation;
        };
    }

    private static Content errorContent() {
        return new Content().addMediaType("application/json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA)));
    }
}
