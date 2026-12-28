package com.nexxserve.nexxauth.service.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

/** A channel sends only when every layer lets it, and the outermost reason is reported. */
class NotifyChannelAvailabilityTest {

    private final NexxnotifyAdminApi nexxnotify = mock(NexxnotifyAdminApi.class);
    private final PlatformServicePolicy policy = mock(PlatformServicePolicy.class);
    private final NotifyChannelAvailability availability = new NotifyChannelAvailability(nexxnotify, policy);
    private final Organisation organisation = organisation();

    @BeforeEach
    void allOpen() {
        when(nexxnotify.configured()).thenReturn(true);
        when(policy.serviceEnabled(eq(7L), eq(PlatformService.NEXXNOTIFY))).thenReturn(true);
        when(nexxnotify.channelStates(any())).thenReturn(states(true));
    }

    @Test
    void everyLayerOpenMeansEveryChannelSends() {
        assertThat(availability.forOrganisation(organisation)).isEmpty();
        assertThat(availability.canSend(organisation, NotifyChannel.EMAIL)).isTrue();
    }

    @Test
    void noNexxnotifyUrlBlocksEverythingWithoutAsking() {
        when(nexxnotify.configured()).thenReturn(false);
        assertThat(availability.forOrganisation(organisation))
                .containsEntry(NotifyChannel.EMAIL, NotifyChannelBlock.NEXXNOTIFY_NOT_CONFIGURED)
                .hasSize(NotifyChannel.values().length);
        verify(nexxnotify, never()).channelStates(any());
    }

    @Test
    void thePlatformsChoiceComesBeforeNexxnotifysState() {
        when(policy.platformBlock(7L, NotifyChannel.SMS)).thenReturn(NotifyChannelBlock.NOT_ALLOWED);
        Map<NotifyChannel, Boolean> states = states(true);
        states.put(NotifyChannel.SMS, false);
        states.put(NotifyChannel.EMAIL, false);
        when(nexxnotify.channelStates("42")).thenReturn(states);

        assertThat(availability.forOrganisation(organisation))
                .containsEntry(NotifyChannel.SMS, NotifyChannelBlock.NOT_ALLOWED)
                .containsEntry(NotifyChannel.EMAIL, NotifyChannelBlock.NOT_SET_UP)
                .doesNotContainKey(NotifyChannel.PUSH);
    }

    @Test
    void nexxnotifyIsAskedForTheOrganisationAsItsTenant() {
        availability.forOrganisation(organisation);
        verify(nexxnotify).channelStates("42");
    }

    @Test
    void anUnreachableNexxnotifyBlocksWhatThePlatformLeftOpen() {
        when(policy.platformBlock(7L, NotifyChannel.PUSH)).thenReturn(NotifyChannelBlock.OFF_FOR_PLATFORM);
        when(nexxnotify.channelStates(any())).thenThrow(new ResourceAccessException("down"));

        assertThat(availability.forOrganisation(organisation))
                .containsEntry(NotifyChannel.EMAIL, NotifyChannelBlock.NEXXNOTIFY_UNREACHABLE)
                .containsEntry(NotifyChannel.PUSH, NotifyChannelBlock.OFF_FOR_PLATFORM);
    }

    @Test
    void theSystemViewIsNexxnotifysGlobalState() {
        Map<NotifyChannel, Boolean> states = states(false);
        states.put(NotifyChannel.EMAIL, true);
        when(nexxnotify.channelStates(null)).thenReturn(states);

        assertThat(availability.systemCanSend(NotifyChannel.EMAIL)).isTrue();
        assertThat(availability.system()).containsEntry(NotifyChannel.SMS, NotifyChannelBlock.NOT_SET_UP);
    }

    private static Map<NotifyChannel, Boolean> states(boolean on) {
        Map<NotifyChannel, Boolean> states = new EnumMap<>(NotifyChannel.class);
        for (NotifyChannel channel : NotifyChannel.values()) {
            states.put(channel, on);
        }
        return states;
    }

    private static Organisation organisation() {
        Platform platform = new Platform();
        platform.setId(7L);
        Organisation organisation = new Organisation();
        organisation.setId(42L);
        organisation.setPlatform(platform);
        return organisation;
    }
}
