package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.response.OrgAuthOptionsResponse;
import com.nexxserve.nexxauth.dto.response.OrgAuthOptionsResponse.VerificationLevel;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds {@link OrgAuthOptionsResponse}: an organisation's sign-in options, for one client. */
@Service
public class OrgAuthOptionsService {

    private final OrgAuthGate gate;
    private final OrganisationAuthConfigService authConfigService;
    private final NotifyChannelAvailability availability;
    private final SignInMethods methods;

    public OrgAuthOptionsService(OrgAuthGate gate, OrganisationAuthConfigService authConfigService,
                                 NotifyChannelAvailability availability, SignInMethods methods) {
        this.methods = methods;
        this.gate = gate;
        this.authConfigService = authConfigService;
        this.availability = availability;
    }

    @Transactional(readOnly = true)
    public OrgAuthOptionsResponse options(String platformSlug, String clientId, Long organisationId) {
        OrganisationClient client = gate.client(clientId);
        return options(gate.organisation(platformSlug, client, organisationId), client);
    }

    /**
     * What sign-in and sign-up offer through {@code client} (may be null):
     * only what works now, and what the client allows.
     */
    @Transactional(readOnly = true)
    public OrgAuthOptionsResponse options(Organisation organisation, OrganisationClient client) {
        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        Map<NotifyChannel, NotifyChannelBlock> blocks = availability.forOrganisation(organisation);
        boolean emailSends = !blocks.containsKey(NotifyChannel.EMAIL);
        boolean smsSends = !blocks.containsKey(NotifyChannel.SMS);

        List<OrgIdentifierType> identifiers = new ArrayList<>();
        if (organisation.isUsernameCanLogin()) identifiers.add(OrgIdentifierType.USERNAME);
        if (organisation.isEmailCanLogin()) identifiers.add(OrgIdentifierType.EMAIL);
        if (organisation.isPhoneCanLogin()) identifiers.add(OrgIdentifierType.PHONE);

        List<VerificationChannel> codeChannels = new ArrayList<>();
        if (methods.clientAllows(client, null, SignInMethod.CODE)) {
            if (emailSends && methods.enabled(organisation, config, SignInMethod.CODE, VerificationChannel.EMAIL)) {
                codeChannels.add(VerificationChannel.EMAIL);
            }
            if (smsSends && methods.enabled(organisation, config, SignInMethod.CODE, VerificationChannel.SMS)) {
                codeChannels.add(VerificationChannel.SMS);
            }
        }
        List<VerificationChannel> resetChannels = new ArrayList<>();
        if (config.isPasswordResetEnabled() && config.isPasswordEnabled()) {
            if (emailSends) resetChannels.add(VerificationChannel.EMAIL);
            if (smsSends) resetChannels.add(VerificationChannel.SMS);
        }

        return new OrgAuthOptionsResponse(
                organisation.getId(),
                identifiers,
                methods.enabled(organisation, config, SignInMethod.PASSWORD, null)
                        && methods.clientAllows(client, null, SignInMethod.PASSWORD),
                !codeChannels.isEmpty(),
                codeChannels,
                client == null || client.isAllowRegister(),
                level(config.isRequireEmailVerificationOnRegister(), config.isEmailVerificationEnabled(),
                        blocks, NotifyChannel.EMAIL),
                level(config.isRequirePhoneVerificationOnRegister(), config.isPhoneVerificationEnabled(),
                        blocks, NotifyChannel.SMS),
                !resetChannels.isEmpty(),
                resetChannels,
                config.isTwoFactorEnabled() || (client != null && client.isRequireMfa()),
                client != null && client.isCaptchaRequired(),
                config.getVerificationMode());
    }

    /** Mirrors {@link OrgUserActions}: required only while a code can be sent, offered only when it sends now. */
    private static VerificationLevel level(boolean required, boolean enabled,
                                           Map<NotifyChannel, NotifyChannelBlock> blocks, NotifyChannel channel) {
        if (required && NotifyChannelAvailability.canRequire(blocks, channel)) {
            return VerificationLevel.REQUIRED;
        }
        return (required || enabled) && !blocks.containsKey(channel) ? VerificationLevel.OPTIONAL
                : VerificationLevel.OFF;
    }
}
