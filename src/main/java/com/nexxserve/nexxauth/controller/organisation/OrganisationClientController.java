package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.response.EffectiveClientSettingsResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationClientResponse;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.organisation.OrganisationClientService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Clients of an organisation (the external apps talking to its API). Reads
 * require platform membership or org read access; writes the super user role.
 * The create and rotate-token responses carry the client's static token —
 * the only time it is ever shown.
 */
@RestController
@Tag(name = OpenApiConfig.CLIENTS)
@RequestMapping("/{slug}/organisations/{organisationId}/clients")
public class OrganisationClientController {

    private final OrganisationClientService clientService;

    public OrganisationClientController(OrganisationClientService clientService) {
        this.clientService = clientService;
    }

    @Operation(summary = "List clients", description = "Who may call: any platform member, or an organisation user who can read users. Clients never read client configuration.")
    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public List<OrganisationClientResponse> list(@PathVariable String slug,
                                                 @PathVariable Long organisationId,
                                                 @AuthenticationPrincipal OrgActor requester) {
        return clientService.list(slug, organisationId, requester);
    }

    @Operation(summary = "Create a client", description = "The type fixes what the client can ever do: WEB "
            + "and apps reach end-user sign-in only; SERVER always has a token and may be given services "
            + "(default: all but PAYMENTS). A token is in this response only. " + "Who may call: a platform super user.")
    @ApiResponse(responseCode = "400", description = "Invalid settings: a service the type cannot hold, a bad "
            + "IP range or country code, or an authentication value the type contradicts")
    @ApiResponse(responseCode = "409", description = "A client with this name already exists")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPER_USER')")
    public OrganisationClientResponse create(@PathVariable String slug,
                                             @PathVariable Long organisationId,
                                             @AuthenticationPrincipal OrgActor requester,
                                             @Valid @RequestBody CreateOrganisationClientRequest request) {
        return clientService.create(slug, organisationId, requester, request);
    }

    @Operation(summary = "Get a client", description = "Who may call: any platform member, or an organisation user who can read users. Clients never read client configuration.")
    @GetMapping("/{clientKey}")
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public OrganisationClientResponse get(@PathVariable String slug,
                                          @PathVariable Long organisationId,
                                          @PathVariable String clientKey,
                                          @AuthenticationPrincipal OrgActor requester) {
        return clientService.get(slug, organisationId, clientKey, requester);
    }

    /** The client's settings with the organisation's defaults filled in, and where each came from. */
    @Operation(summary = "A client's effective settings", description = "Each setting as sign-in applies it, "
            + "with organisation defaults filled in and `source` CLIENT or ORGANISATION. " + "Who may call: any platform member, or an organisation user who can read users. Clients never read client configuration.")
    @GetMapping("/{clientKey}/effective")
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public EffectiveClientSettingsResponse effective(@PathVariable String slug,
                                                     @PathVariable Long organisationId,
                                                     @PathVariable String clientKey,
                                                     @AuthenticationPrincipal OrgActor requester) {
        return clientService.effective(slug, organisationId, clientKey, requester);
    }

    @Operation(summary = "Change a client", description = "Only the fields sent change; `services` replaces "
            + "the list. Takes effect on the client's next request, and every change is audited with old and "
            + "new values. " + "Who may call: a platform super user.")
    @ApiResponse(responseCode = "400", description = "Invalid settings: a service the type cannot hold, a bad "
            + "IP range or country code, or an authentication value the type contradicts")
    @ApiResponse(responseCode = "409", description = "A client with this name already exists")
    @PatchMapping("/{clientKey}")
    @PreAuthorize("hasRole('SUPER_USER')")
    public OrganisationClientResponse update(@PathVariable String slug,
                                             @PathVariable Long organisationId,
                                             @PathVariable String clientKey,
                                             @AuthenticationPrincipal OrgActor requester,
                                             @Valid @RequestBody UpdateOrganisationClientRequest request) {
        return clientService.update(slug, organisationId, clientKey, requester, request);
    }

    @Operation(summary = "Delete a client", description = "Its id and token stop working at once. " + "Who may call: a platform super user.")
    @DeleteMapping("/{clientKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_USER')")
    public ResponseEntity<Void> delete(@PathVariable String slug,
                                       @PathVariable Long organisationId,
                                       @PathVariable String clientKey,
                                       @AuthenticationPrincipal OrgActor requester) {
        clientService.delete(slug, organisationId, clientKey, requester);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Replace a client's token", description = "The old token stops working at once; "
            + "the new one is in this response only. " + "Who may call: a platform super user.")
    @ApiResponse(responseCode = "400", description = "The client has no token (WEB, or an app without one)")
    @PostMapping("/{clientKey}/rotate-token")
    @PreAuthorize("hasRole('SUPER_USER')")
    public OrganisationClientResponse rotateToken(@PathVariable String slug,
                                                  @PathVariable Long organisationId,
                                                  @PathVariable String clientKey,
                                                  @AuthenticationPrincipal OrgActor requester) {
        return clientService.rotateToken(slug, organisationId, clientKey, requester);
    }
}
