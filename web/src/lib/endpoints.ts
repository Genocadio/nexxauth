import { API_BASE_URL } from "@/lib/constants";
import type { OrgUserListParams } from "@/types/requests";

/**
 * Single source of truth for API paths. Builders are parameterised by the
 * path segments the backend uses, so callers never interpolate URLs by hand.
 */
export const endpoints = {
  platformAuth: {
    register: `${API_BASE_URL}/auth/register`,
    login: `${API_BASE_URL}/auth/login`,
    refresh: `${API_BASE_URL}/auth/refresh`,
    logout: `${API_BASE_URL}/auth/logout`,
    me: `${API_BASE_URL}/auth/me`,
    changePassword: `${API_BASE_URL}/auth/me/password`,
    twoFactor: `${API_BASE_URL}/auth/me/two-factor`,
    authenticator: `${API_BASE_URL}/auth/me/authenticator`,
    authenticatorConfirm: `${API_BASE_URL}/auth/me/authenticator/confirm`,
    authenticatorRemove: `${API_BASE_URL}/auth/me/authenticator/remove`,
    recoveryCodes: `${API_BASE_URL}/auth/me/authenticator/recovery-codes`,
    verifyAuthenticator: `${API_BASE_URL}/auth/authenticator/verify`,
    options: `${API_BASE_URL}/auth/options`,
    verifyEmail: `${API_BASE_URL}/auth/email-verification/verify`,
    resendEmailVerification: `${API_BASE_URL}/auth/email-verification/resend`,
    passwordResetRequest: `${API_BASE_URL}/auth/password-reset/request`,
    passwordResetConfirm: `${API_BASE_URL}/auth/password-reset/confirm`,
  },

  /** POST: create a platform as the signed-in account. */
  platforms: `${API_BASE_URL}/platforms`,

  platform: (slug: string) => ({
    get: `${API_BASE_URL}/${slug}`,
    members: `${API_BASE_URL}/${slug}/members`,
    member: (accountId: number) => `${API_BASE_URL}/${slug}/members/${accountId}`,
    leave: `${API_BASE_URL}/${slug}/members/me`,
    invitations: `${API_BASE_URL}/${slug}/invitations`,
    invitation: (invitationId: number) => `${API_BASE_URL}/${slug}/invitations/${invitationId}`,
    resendInvitation: (invitationId: number) => `${API_BASE_URL}/${slug}/invitations/${invitationId}/resend`,
  }),

  /** Answering an invitation link (token in the body). */
  invitations: {
    preview: `${API_BASE_URL}/invitations/preview`,
    accept: `${API_BASE_URL}/invitations/accept`,
    decline: `${API_BASE_URL}/invitations/decline`,
  },

  /** Slug availability/suggestions; type + name/slug are query params. */
  slugSuggestions: `${API_BASE_URL}/slug-suggestions`,

  services: (platformSlug: string) => ({
    nexxnotifyStatus: `${API_BASE_URL}/${platformSlug}/services/nexxnotify/status`,
    overview: `${API_BASE_URL}/${platformSlug}/services`,
    notifyChannel: (channel: string) => `${API_BASE_URL}/${platformSlug}/services/nexxnotify/channels/${channel}`,
    nexxpayConfig: `${API_BASE_URL}/${platformSlug}/services/nexxpay/config`,
    nexxpayMethod: (method: string) => `${API_BASE_URL}/${platformSlug}/services/nexxpay/methods/${method}`,
  }),

  nexxpay: (platformSlug: string, organisationId: number) => {
    const org = `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}`;
    return {
      config: `${org}/nexxpay/config`,
      method: (method: string) => `${org}/nexxpay/methods/${method}`,
      credentials: (method: string) => `${org}/nexxpay/methods/${method}/credentials`,
      testCredentials: (method: string) => `${org}/nexxpay/methods/${method}/credentials/test`,
      payments: `${org}/payments`,
      paymentEvents: (paymentId: number) => `${org}/payments/${paymentId}/events`,
      paymentReview: (paymentId: number) => `${org}/payments/${paymentId}/review`,
    };
  },

  webhooks: (platformSlug: string, organisationId: number) => {
    const base = `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/webhooks`;
    return {
      deliveries: `${base}/deliveries`,
      delivery: (deliveryId: number) => `${base}/deliveries/${deliveryId}`,
      redeliver: (deliveryId: number) => `${base}/deliveries/${deliveryId}/redeliver`,
      test: `${base}/test`,
      endpoints: `${base}/endpoints`,
      events: `${base}/events`,
      endpoint: (endpointId: number) => `${base}/endpoints/${endpointId}`,
      endpointTest: (endpointId: number) => `${base}/endpoints/${endpointId}/test`,
    };
  },

  organisations: (platformSlug: string) => ({
    list: `${API_BASE_URL}/${platformSlug}/organisations`,
    one: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}`,
    users: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users`,
    user: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}`,
    usersWithParams: (organisationId: number, params: OrgUserListParams) => {
      const query = new URLSearchParams();
      if (params.status && params.status !== "all") query.set("status", params.status);
      if (params.search?.trim()) query.set("search", params.search.trim());
      if (params.page) query.set("page", String(params.page));
      if (params.size) query.set("size", String(params.size));
      const suffix = query.toString();
      return `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users${suffix ? `?${suffix}` : ""}`;
    },
    userSummary: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/summary`,
    myUser: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/me`,
    myDeletionCode: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/me/delete-code`,
    restoreUser: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/restore`,
    // -- per-user settings (what the Settings dialog drives) ----------------
    userVerifications: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/verifications`,
    userPasswordReset: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/password-reset`,
    userEmailVerified: (organisationId: number, userId: number, emailId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/emails/${emailId}/verified`,
    userPhoneVerified: (organisationId: number, userId: number, phoneId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/phones/${phoneId}/verified`,
    userEmails: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/emails`,
    userEmail: (organisationId: number, userId: number, emailId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/emails/${emailId}`,
    userEmailPrimary: (organisationId: number, userId: number, emailId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/emails/${emailId}/primary`,
    userPhones: (organisationId: number, userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/phones`,
    userPhone: (organisationId: number, userId: number, phoneId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/phones/${phoneId}`,
    userPhonePrimary: (organisationId: number, userId: number, phoneId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/users/${userId}/phones/${phoneId}/primary`,
    roles: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/roles`,
    role: (organisationId: number, roleId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/roles/${roleId}`,
    authConfig: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/auth-config`,
    notifyChannels: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/notify-channels`,
    notifications: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/notifications`,
    notificationTemplates: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/notification-templates`,
    sessionSettings: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/session-settings`,
    userFields: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/user-fields`,
    userField: (organisationId: number, fieldId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/user-fields/${fieldId}`,
    keys: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/keys`,
    revokeKey: (organisationId: number, kid: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/keys/${encodeURIComponent(kid)}/revoke`,
    rotateKey: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/keys/rotate`,
    clients: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients`,
    client: (organisationId: number, clientKey: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients/${clientKey}`,
    clientEffective: (organisationId: number, clientKey: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients/${clientKey}/effective`,
    clientTypes: `${API_BASE_URL}/${platformSlug}/client-types`,
    rotateClientToken: (organisationId: number, clientKey: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients/${clientKey}/rotate-token`,
    nexxnotifyConfig: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/nexxnotify/config`,
    nexxnotifyChannel: (organisationId: number, channel: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/nexxnotify/channels/${channel}`,
    nexxnotifyProfiles: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/nexxnotify/profiles`,
    nexxnotifyProfile: (organisationId: number, id: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/nexxnotify/profiles/${id}`,
    nexxnotifyPolicy: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/nexxnotify/policy`,
    // -- client links -------------------------------------------------------
    clientLinks: (organisationId: number, clientKey: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients/${clientKey}/links`,
    clientLink: (organisationId: number, clientKey: string, linkId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/clients/${clientKey}/links/${linkId}`,
  }),

  orgAuth: (platformSlug: string) => ({
    register: `${API_BASE_URL}/${platformSlug}/auth/register`,
    login: `${API_BASE_URL}/${platformSlug}/auth/login`,
    refresh: `${API_BASE_URL}/${platformSlug}/auth/refresh`,
    logout: `${API_BASE_URL}/${platformSlug}/auth/logout`,
  }),

  docs: (platformSlug: string) => ({
    context: (organisationId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/docs/context`,
  }),

  logs: (platformSlug: string) => ({
    list: `${API_BASE_URL}/${platformSlug}/logs`,
    stream: `${API_BASE_URL}/${platformSlug}/logs/stream`,
  }),

  sessions: (platformSlug: string, organisationId: number) => ({
    list: `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/sessions`,
    summary: `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/sessions/summary`,
    revoke: (sessionId: string) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/sessions/${sessionId}`,
    revokeAllForUser: (userId: number) =>
      `${API_BASE_URL}/${platformSlug}/organisations/${organisationId}/sessions?userId=${userId}`,
  }),
};
