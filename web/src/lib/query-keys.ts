/**
 * Central query-key definitions. Every page and mutation refers to these so
 * invalidations always match the keys queries were registered under.
 */
export const queryKeys = {
  me: ["auth", "me"] as const,
  platform: ["platform"] as const,
  platformMembers: ["platform-members"] as const,
  platformInvitations: ["platform-invitations"] as const,

  organisations: ["organisations"] as const,
  organisation: (organisationId: number) => ["organisation", organisationId] as const,
  orgUsers: (organisationId: number) => [...queryKeys.organisation(organisationId), "users"] as const,
  /** Filtered list; keeps orgUsers(orgId) as a prefix so every existing
   * invalidation still refreshes all filtered views. */
  orgUserList: (organisationId: number, params: { status?: string; search?: string }) =>
    [...queryKeys.orgUsers(organisationId), params.status ?? "all", params.search ?? ""] as const,
  orgUser: (organisationId: number, userId: number) =>
    [...queryKeys.orgUsers(organisationId), userId] as const,
  orgRoles: (organisationId: number) => [...queryKeys.organisation(organisationId), "roles"] as const,
  orgAuthConfig: (organisationId: number) => [...queryKeys.organisation(organisationId), "auth-config"] as const,
  orgNotificationTemplates: (organisationId: number) =>
    [...queryKeys.organisation(organisationId), "notification-templates"] as const,
  orgSessionSettings: (organisationId: number) =>
    [...queryKeys.organisation(organisationId), "session-settings"] as const,
  orgUserFields: (organisationId: number) => [...queryKeys.organisation(organisationId), "user-fields"] as const,
  orgKeys: (organisationId: number) => [...queryKeys.organisation(organisationId), "keys"] as const,
  orgClients: (organisationId: number) => [...queryKeys.organisation(organisationId), "clients"] as const,
  orgSessions: (organisationId: number, userId?: number) =>
    [...queryKeys.organisation(organisationId), "sessions", userId ?? "all"] as const,
  docsContext: (platformSlug: string, organisationId: number) =>
    ["docs", platformSlug, organisationId] as const,
  logs: (platformSlug: string) => ["logs", platformSlug] as const,
} as const;
