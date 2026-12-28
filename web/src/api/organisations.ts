import { del, get, patch, post, put } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type { NotifyChannelAvailabilityResponse } from "@/lib/notify-channels";
import type {
  OrganisationAuthConfigResponse,
  OrganisationClientResponse,
  OrganisationKeyResponse,
  OrganisationNotificationTemplates,
  OrganisationResponse,
  OrganisationRoleResponse,
  OrganisationSessionSettingsResponse,
  OrganisationUserFieldResponse,
  OrganisationUserResponse,
  OrganisationUserSummaryResponse,
  PageResponse,
  VerificationRequestResponse,
} from "@/types/api";
import type {
  AddUserEmailRequest,
  AddUserPhoneRequest,
  CreateOrganisationClientLinkRequest,
  CreateOrganisationClientRequest,
  CreateOrganisationRequest,
  CreateOrganisationRoleRequest,
  CreateOrganisationUserFieldRequest,
  CreateOrganisationUserRequest,
  DeleteOwnAccountRequest,
  OrgUserListParams,
  SendPasswordResetRequest,
  SendUserVerificationRequest,
  SetAddressVerifiedRequest,
  UpdateOrganisationAuthConfigRequest,
  UpdateOrganisationClientLinkRequest,
  UpdateOrganisationClientRequest,
  UpdateOrganisationRequest,
  UpdateOrganisationRoleRequest,
  UpdateOrganisationSessionSettingsRequest,
  UpdateOrganisationTemplatesRequest,
  UpdateOrganisationUserFieldRequest,
  UpdateOrganisationUserRequest,
} from "@/types/requests";
import type { ClientTypeInfo, EffectiveClientSettings, OrganisationClientLinkResponse } from "@/types/api";

/** Organisation endpoints, addressed under the platform slug. */
export const organisationsApi = {
  list: (platformSlug: string) => get<OrganisationResponse[]>(endpoints.organisations(platformSlug).list, "platform"),
  create: (platformSlug: string, body: CreateOrganisationRequest) =>
    post<OrganisationResponse>(endpoints.organisations(platformSlug).list, body, "platform"),
  get: (platformSlug: string, organisationId: number) =>
    get<OrganisationResponse>(endpoints.organisations(platformSlug).one(organisationId), "platform"),
  update: (platformSlug: string, organisationId: number, body: UpdateOrganisationRequest) =>
    patch<OrganisationResponse>(
      endpoints.organisations(platformSlug).one(organisationId),
      body,
      "platform",
    ),
  remove: (platformSlug: string, organisationId: number) =>
    del<void>(endpoints.organisations(platformSlug).one(organisationId), "platform"),

  // -- users ---------------------------------------------------------------
  users: (platformSlug: string, organisationId: number, params: OrgUserListParams = {}) =>
    get<PageResponse<OrganisationUserResponse>>(
      endpoints.organisations(platformSlug).usersWithParams(organisationId, params),
      "platform",
    ),
  userSummary: (platformSlug: string, organisationId: number) =>
    get<OrganisationUserSummaryResponse>(endpoints.organisations(platformSlug).userSummary(organisationId), "platform"),
  getUser: (platformSlug: string, organisationId: number, userId: number) =>
    get<OrganisationUserResponse>(endpoints.organisations(platformSlug).user(organisationId, userId), "platform"),
  createUser: (platformSlug: string, organisationId: number, body: CreateOrganisationUserRequest) =>
    post<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).users(organisationId),
      body,
      "platform",
    ),
  updateUser: (
    platformSlug: string,
    organisationId: number,
    userId: number,
    body: UpdateOrganisationUserRequest,
  ) =>
    patch<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).user(organisationId, userId),
      body,
      "platform",
    ),
  deleteUser: (platformSlug: string, organisationId: number, userId: number) =>
    del<void>(endpoints.organisations(platformSlug).user(organisationId, userId), "platform"),
  restoreUser: (platformSlug: string, organisationId: number, userId: number) =>
    post<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).restoreUser(organisationId, userId),
      undefined,
      "platform",
    ),
  /** Self-service delete with re-authentication (password or one-time code). */
  deleteMyAccount: (platformSlug: string, organisationId: number, body: DeleteOwnAccountRequest) =>
    del<void>(endpoints.organisations(platformSlug).myUser(organisationId), "platform", body),
  requestMyDeletionCode: (platformSlug: string, organisationId: number, body: DeleteOwnAccountRequest) =>
    post<VerificationRequestResponse>(
      endpoints.organisations(platformSlug).myDeletionCode(organisationId),
      body,
      "platform",
    ),

  // -- per-user settings ---------------------------------------------------
  /** Sends a code or link to one of the user's own addresses so they can
   * prove ownership now, rather than waiting for their next sign-in. */
  sendUserVerification: (
    platformSlug: string,
    organisationId: number,
    userId: number,
    body: SendUserVerificationRequest,
  ) =>
    post<VerificationRequestResponse>(
      endpoints.organisations(platformSlug).userVerifications(organisationId, userId),
      body,
      "platform",
    ),
  /** Starts a reset the user completes themselves, so they pick their own
   * password. The administrator never sees or sets it. */
  sendUserPasswordReset: (
    platformSlug: string,
    organisationId: number,
    userId: number,
    body: SendPasswordResetRequest = {},
  ) =>
    post<VerificationRequestResponse>(
      endpoints.organisations(platformSlug).userPasswordReset(organisationId, userId),
      body,
      "platform",
    ),
  setEmailVerified: (
    platformSlug: string,
    organisationId: number,
    userId: number,
    emailId: number,
    body: SetAddressVerifiedRequest,
  ) =>
    patch<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userEmailVerified(organisationId, userId, emailId),
      body,
      "platform",
    ),
  setPhoneVerified: (
    platformSlug: string,
    organisationId: number,
    userId: number,
    phoneId: number,
    body: SetAddressVerifiedRequest,
  ) =>
    patch<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userPhoneVerified(organisationId, userId, phoneId),
      body,
      "platform",
    ),
  addEmail: (platformSlug: string, organisationId: number, userId: number, body: AddUserEmailRequest) =>
    post<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userEmails(organisationId, userId),
      body,
      "platform",
    ),
  deleteEmail: (platformSlug: string, organisationId: number, userId: number, emailId: number) =>
    del<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userEmail(organisationId, userId, emailId),
      "platform",
    ),
  setPrimaryEmail: (platformSlug: string, organisationId: number, userId: number, emailId: number) =>
    put<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userEmailPrimary(organisationId, userId, emailId),
      undefined,
      "platform",
    ),
  addPhone: (platformSlug: string, organisationId: number, userId: number, body: AddUserPhoneRequest) =>
    post<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userPhones(organisationId, userId),
      body,
      "platform",
    ),
  deletePhone: (platformSlug: string, organisationId: number, userId: number, phoneId: number) =>
    del<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userPhone(organisationId, userId, phoneId),
      "platform",
    ),
  setPrimaryPhone: (platformSlug: string, organisationId: number, userId: number, phoneId: number) =>
    put<OrganisationUserResponse>(
      endpoints.organisations(platformSlug).userPhonePrimary(organisationId, userId, phoneId),
      undefined,
      "platform",
    ),

  // -- roles ---------------------------------------------------------------
  roles: (platformSlug: string, organisationId: number) =>
    get<OrganisationRoleResponse[]>(endpoints.organisations(platformSlug).roles(organisationId), "platform"),
  createRole: (platformSlug: string, organisationId: number, body: CreateOrganisationRoleRequest) =>
    post<OrganisationRoleResponse>(
      endpoints.organisations(platformSlug).roles(organisationId),
      body,
      "platform",
    ),
  updateRole: (
    platformSlug: string,
    organisationId: number,
    roleId: number,
    body: UpdateOrganisationRoleRequest,
  ) =>
    patch<OrganisationRoleResponse>(
      endpoints.organisations(platformSlug).role(organisationId, roleId),
      body,
      "platform",
    ),
  deleteRole: (platformSlug: string, organisationId: number, roleId: number) =>
    del<void>(endpoints.organisations(platformSlug).role(organisationId, roleId), "platform"),

  /** Which channels the organisation can send on now, and why not when it cannot. */
  notifyChannels: (platformSlug: string, organisationId: number) =>
    get<NotifyChannelAvailabilityResponse[]>(
      endpoints.organisations(platformSlug).notifyChannels(organisationId),
      "platform",
    ),

  // -- auth config & session settings --------------------------------------
  authConfig: (platformSlug: string, organisationId: number) =>
    get<OrganisationAuthConfigResponse>(
      endpoints.organisations(platformSlug).authConfig(organisationId),
      "platform",
    ),
  updateAuthConfig: (platformSlug: string, organisationId: number, body: UpdateOrganisationAuthConfigRequest) =>
    patch<OrganisationAuthConfigResponse>(
      endpoints.organisations(platformSlug).authConfig(organisationId),
      body,
      "platform",
    ),
  notificationTemplates: (platformSlug: string, organisationId: number) =>
    get<OrganisationNotificationTemplates>(
      endpoints.organisations(platformSlug).notificationTemplates(organisationId),
      "platform",
    ),
  updateNotificationTemplates: (
    platformSlug: string,
    organisationId: number,
    body: UpdateOrganisationTemplatesRequest,
  ) =>
    put<OrganisationNotificationTemplates>(
      endpoints.organisations(platformSlug).notificationTemplates(organisationId),
      body,
      "platform",
    ),
  sessionSettings: (platformSlug: string, organisationId: number) =>
    get<OrganisationSessionSettingsResponse>(
      endpoints.organisations(platformSlug).sessionSettings(organisationId),
      "platform",
    ),
  updateSessionSettings: (
    platformSlug: string,
    organisationId: number,
    body: UpdateOrganisationSessionSettingsRequest,
  ) =>
    patch<OrganisationSessionSettingsResponse>(
      endpoints.organisations(platformSlug).sessionSettings(organisationId),
      body,
      "platform",
    ),

  // -- user fields ---------------------------------------------------------
  userFields: (platformSlug: string, organisationId: number) =>
    get<OrganisationUserFieldResponse[]>(
      endpoints.organisations(platformSlug).userFields(organisationId),
      "platform",
    ),
  createUserField: (platformSlug: string, organisationId: number, body: CreateOrganisationUserFieldRequest) =>
    post<OrganisationUserFieldResponse>(
      endpoints.organisations(platformSlug).userFields(organisationId),
      body,
      "platform",
    ),
  updateUserField: (
    platformSlug: string,
    organisationId: number,
    fieldId: number,
    body: UpdateOrganisationUserFieldRequest,
  ) =>
    patch<OrganisationUserFieldResponse>(
      endpoints.organisations(platformSlug).userField(organisationId, fieldId),
      body,
      "platform",
    ),
  deleteUserField: (platformSlug: string, organisationId: number, fieldId: number) =>
    del<void>(endpoints.organisations(platformSlug).userField(organisationId, fieldId), "platform"),

  // -- signing keys --------------------------------------------------------
  keys: (platformSlug: string, organisationId: number) =>
    get<OrganisationKeyResponse[]>(endpoints.organisations(platformSlug).keys(organisationId)),
  /** Revokes a key at once (compromise response); revoking the active one also makes a fresh key. */
  revokeKey: (platformSlug: string, organisationId: number, kid: string) =>
    post<OrganisationKeyResponse>(endpoints.organisations(platformSlug).revokeKey(organisationId, kid), undefined, "platform"),
  rotateKey: (platformSlug: string, organisationId: number) =>
    post<OrganisationKeyResponse>(endpoints.organisations(platformSlug).rotateKey(organisationId), undefined, "platform"),

  // -- clients -------------------------------------------------------------
  clients: (platformSlug: string, organisationId: number) =>
    get<OrganisationClientResponse[]>(endpoints.organisations(platformSlug).clients(organisationId), "platform"),
  /** What a client really does once the organisation's defaults are filled in. */
  clientEffective: (platformSlug: string, organisationId: number, clientKey: string) =>
    get<EffectiveClientSettings>(endpoints.organisations(platformSlug).clientEffective(organisationId, clientKey), "platform"),
  /** Each client type's allowed and default services. */
  clientTypes: (platformSlug: string) =>
    get<ClientTypeInfo[]>(endpoints.organisations(platformSlug).clientTypes, "platform"),
  getClient: (platformSlug: string, organisationId: number, clientKey: string) =>
    get<OrganisationClientResponse>(endpoints.organisations(platformSlug).client(organisationId, clientKey), "platform"),
  createClient: (platformSlug: string, organisationId: number, body: CreateOrganisationClientRequest) =>
    post<OrganisationClientResponse>(
      endpoints.organisations(platformSlug).clients(organisationId),
      body,
      "platform",
    ),
  updateClient: (
    platformSlug: string,
    organisationId: number,
    clientKey: string,
    body: UpdateOrganisationClientRequest,
  ) =>
    patch<OrganisationClientResponse>(
      endpoints.organisations(platformSlug).client(organisationId, clientKey),
      body,
      "platform",
    ),
  deleteClient: (platformSlug: string, organisationId: number, clientKey: string) =>
    del<void>(endpoints.organisations(platformSlug).client(organisationId, clientKey), "platform"),
  rotateClientToken: (platformSlug: string, organisationId: number, clientKey: string) =>
    post<OrganisationClientResponse>(
      endpoints.organisations(platformSlug).rotateClientToken(organisationId, clientKey),
      undefined,
      "platform",
    ),

  // -- client links --------------------------------------------------------
  clientLinks: (platformSlug: string, organisationId: number, clientKey: string) =>
    get<OrganisationClientLinkResponse[]>(
      endpoints.organisations(platformSlug).clientLinks(organisationId, clientKey),
      "platform",
    ),
  createClientLink: (
    platformSlug: string,
    organisationId: number,
    clientKey: string,
    body: CreateOrganisationClientLinkRequest,
  ) =>
    post<OrganisationClientLinkResponse>(
      endpoints.organisations(platformSlug).clientLinks(organisationId, clientKey),
      body,
      "platform",
    ),
  updateClientLink: (
    platformSlug: string,
    organisationId: number,
    clientKey: string,
    linkId: number,
    body: UpdateOrganisationClientLinkRequest,
  ) =>
    patch<OrganisationClientLinkResponse>(
      endpoints.organisations(platformSlug).clientLink(organisationId, clientKey, linkId),
      body,
      "platform",
    ),
  deleteClientLink: (
    platformSlug: string,
    organisationId: number,
    clientKey: string,
    linkId: number,
  ) =>
    del<void>(
      endpoints.organisations(platformSlug).clientLink(organisationId, clientKey, linkId),
      "platform",
    ),
};
