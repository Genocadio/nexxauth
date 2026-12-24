import { del, get, patch, post } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type {
  InvitationPreviewResponse,
  PlatformInvitationResponse,
  PlatformMemberResponse,
  PlatformMembershipSummary,
  PlatformResponse,
  SentInvitationResponse,
} from "@/types/api";
import type {
  CreatePlatformRequest,
  InvitationTokenRequest,
  InviteMemberRequest,
  UpdateMemberRoleRequest,
} from "@/types/requests";

/** A platform, its members and its invitations (super users manage the last two). */
export const platformApi = {
  create: (body: CreatePlatformRequest) => post<PlatformResponse>(endpoints.platforms, body, "platform"),
  get: (slug: string) => get<PlatformResponse>(endpoints.platform(slug).get, "platform"),

  members: (slug: string) => get<PlatformMemberResponse[]>(endpoints.platform(slug).members, "platform"),
  changeRole: (slug: string, accountId: number, body: UpdateMemberRoleRequest) =>
    patch<PlatformMemberResponse>(endpoints.platform(slug).member(accountId), body, "platform"),
  removeMember: (slug: string, accountId: number) =>
    del<void>(endpoints.platform(slug).member(accountId), "platform"),
  leave: (slug: string) => del<void>(endpoints.platform(slug).leave, "platform"),

  invitations: (slug: string) =>
    get<PlatformInvitationResponse[]>(endpoints.platform(slug).invitations, "platform"),
  invite: (slug: string, body: InviteMemberRequest) =>
    post<SentInvitationResponse>(endpoints.platform(slug).invitations, body, "platform"),
  resendInvitation: (slug: string, invitationId: number) =>
    post<SentInvitationResponse>(endpoints.platform(slug).resendInvitation(invitationId), undefined, "platform"),
  revokeInvitation: (slug: string, invitationId: number) =>
    del<void>(endpoints.platform(slug).invitation(invitationId), "platform"),
};

/** Answering an invitation link: preview is public, accept/decline need the invited account signed in. */
export const invitationApi = {
  preview: (token: string) =>
    post<InvitationPreviewResponse>(endpoints.invitations.preview, { token } satisfies InvitationTokenRequest),
  accept: (token: string) =>
    post<PlatformMembershipSummary>(endpoints.invitations.accept, { token } satisfies InvitationTokenRequest, "platform"),
  decline: (token: string) =>
    post<void>(endpoints.invitations.decline, { token } satisfies InvitationTokenRequest, "platform"),
};
