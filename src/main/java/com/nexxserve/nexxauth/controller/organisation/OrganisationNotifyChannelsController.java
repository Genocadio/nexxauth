package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.dto.response.NotifyChannelAvailabilityResponse;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.orguser.OrgUserAccess;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Which NexxNotify channels an organisation can send on now, so the console
 * offers verification, resets and codes only where they would go out.
 */
@RestController
@RequestMapping("/{slug}/organisations/{organisationId}/notify-channels")
public class OrganisationNotifyChannelsController {

    private final OrgUserAccess access;
    private final NotifyChannelAvailability availability;

    public OrganisationNotifyChannelsController(OrgUserAccess access, NotifyChannelAvailability availability) {
        this.access = access;
        this.availability = availability;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_USER','READ_ONLY') or hasAuthority('PERM_ORGANISATION_USER_READ')")
    public List<NotifyChannelAvailabilityResponse> channels(@PathVariable String slug,
                                                            @PathVariable Long organisationId,
                                                            @AuthenticationPrincipal OrgActor requester) {
        Organisation organisation = access.forRead(slug, organisationId, requester);
        Map<NotifyChannel, NotifyChannelBlock> blocks = availability.forOrganisation(organisation);
        return Arrays.stream(NotifyChannel.values())
                .map(channel -> new NotifyChannelAvailabilityResponse(channel, !blocks.containsKey(channel),
                        blocks.get(channel)))
                .toList();
    }
}
