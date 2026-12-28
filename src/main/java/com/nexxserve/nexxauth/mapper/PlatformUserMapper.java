package com.nexxserve.nexxauth.mapper;

import com.nexxserve.nexxauth.dto.request.RegisterRequest;
import com.nexxserve.nexxauth.dto.response.InvitationPreviewResponse;
import com.nexxserve.nexxauth.dto.response.PlatformInvitationResponse;
import com.nexxserve.nexxauth.dto.response.PlatformMemberResponse;
import com.nexxserve.nexxauth.dto.response.PlatformMembershipSummary;
import com.nexxserve.nexxauth.dto.response.PlatformUserResponse;
import com.nexxserve.nexxauth.entity.PlatformInvitation;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.PlatformUser;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/** Accounts, their memberships and platform invitations. */
@Mapper
public interface PlatformUserMapper {

    @Mapping(target = "platforms", source = "platforms")
    PlatformUserResponse toResponse(PlatformUser user, List<PlatformMembership> platforms,
                                    boolean authenticatorEnabled, int recoveryCodesLeft, boolean twoStepRequired);

    @Mapping(target = "id", source = "platform.id")
    @Mapping(target = "name", source = "platform.name")
    @Mapping(target = "slug", source = "platform.slug")
    PlatformMembershipSummary toSummary(PlatformMembership membership);

    @Mapping(target = "id", source = "platformUser.id")
    @Mapping(target = "firstName", source = "platformUser.firstName")
    @Mapping(target = "lastName", source = "platformUser.lastName")
    @Mapping(target = "email", source = "platformUser.email")
    @Mapping(target = "joinedAt", source = "createdAt")
    PlatformMemberResponse toMember(PlatformMembership membership);

    @Mapping(target = "invitedBy", source = "invitedBy.email")
    PlatformInvitationResponse toResponse(PlatformInvitation invitation);

    @Mapping(target = "platformName", source = "platform.name")
    @Mapping(target = "platformSlug", source = "platform.slug")
    @Mapping(target = "invitedBy", expression = "java(invitation.getInvitedBy() == null ? null"
            + " : invitation.getInvitedBy().getFirstName() + \" \" + invitation.getInvitedBy().getLastName())")
    InvitationPreviewResponse toPreview(PlatformInvitation invitation);

    @Mapping(target = "password", ignore = true)
    PlatformUser toEntity(RegisterRequest request);
}
