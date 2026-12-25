"use client";

import { useQuery } from "@tanstack/react-query";
import { authApi } from "@/api/auth";
import { organisationsApi } from "@/api/organisations";
import { sessionsApi, type SessionListParams } from "@/api/sessions";
import { platformApi } from "@/api/platform";
import { servicesApi } from "@/api/services";
import { queryKeys } from "@/lib/query-keys";
import { platformSlugOf, platformsOf } from "@/store/authSlice";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import type { OrgUserListParams } from "@/types/requests";

/** Slug of the platform the console is working in (undefined when logged
 * out or when the account has no platform yet). */
export function usePlatformSlug(): string | undefined {
  return platformSlugOf(useAppSelector(selectPlatformSession));
}

/** The signed-in account's role in the platform the console is working in. */
export function usePlatformRole() {
  const session = useAppSelector(selectPlatformSession);
  const slug = platformSlugOf(session);
  return platformsOf(session).find((p) => p.slug === slug)?.role;
}

// ---------------------------------------------------------------------------
// Platform level (slug comes from the session)
// ---------------------------------------------------------------------------

export function usePlatform() {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.platform,
    queryFn: () => platformApi.get(slug!),
    enabled: !!slug,
  });
}

export function usePlatformMembers() {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.platformMembers,
    queryFn: () => platformApi.members(slug!),
    enabled: !!slug,
  });
}

/** Pending invitations; only super users may list them. */
export function usePlatformInvitations(enabled: boolean) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.platformInvitations,
    queryFn: () => platformApi.invitations(slug!),
    enabled: !!slug && enabled,
  });
}

export function useNexxnotifyStatus() {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: ["services", "nexxnotify", "status", platformSlug],
    queryFn: () => servicesApi.nexxnotifyStatus(platformSlug!),
    enabled: !!platformSlug,
    staleTime: 15_000,
    retry: false,
  });
}

export function useNexxnotifyConfig(params?: { scope?: "global" | "tenant"; tenant_id?: string }) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: ["services", "nexxnotify", "config", platformSlug, params?.scope ?? "global", params?.tenant_id ?? ""],
    queryFn: () => servicesApi.getNexxnotifyConfig(platformSlug!, params),
    enabled: !!platformSlug && (params?.scope !== "tenant" || Boolean(params?.tenant_id)),
    retry: false,
  });
}

export function useNexxnotifyTenantPolicy(tenantId: string | undefined) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: ["services", "nexxnotify", "tenant-policy", platformSlug, tenantId ?? ""],
    queryFn: () => servicesApi.getTenantNotifyPolicy(platformSlug!, tenantId!),
    enabled: !!platformSlug && !!tenantId,
    retry: false,
  });
}


export function useOrganisations() {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.organisations,
    queryFn: () => organisationsApi.list(slug!),
    enabled: !!slug,
  });
}

export function useMyProfile() {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.me,
    queryFn: () => authApi.me(),
    enabled: !!slug,
  });
}

// ---------------------------------------------------------------------------
// Organisation level (organisationId comes from the route)
// ---------------------------------------------------------------------------

export function useOrganisation(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.organisation(organisationId),
    queryFn: () => organisationsApi.get(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

/** Account counts for the whole organisation, computed by the server. */
export function useOrgUserSummary(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgUserSummary(organisationId),
    queryFn: () => organisationsApi.userSummary(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgUsers(organisationId: number, params: OrgUserListParams = {}) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgUserList(organisationId, params),
    queryFn: () => organisationsApi.users(platformSlug!, organisationId, params),
    enabled: !!platformSlug && !!organisationId,
  });
}

/**
 * One user in full. The list endpoint does not carry the address collections,
 * so anything that edits addresses (the Settings dialog) reads the user here
 * rather than from the row it was opened from.
 */
export function useOrgUser(organisationId: number, userId: number | null) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgUser(organisationId, userId ?? 0),
    queryFn: () => organisationsApi.getUser(platformSlug!, organisationId, userId!),
    enabled: !!platformSlug && !!organisationId && !!userId,
  });
}

export function useOrgRoles(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgRoles(organisationId),
    queryFn: () => organisationsApi.roles(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgAuthConfig(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgAuthConfig(organisationId),
    queryFn: () => organisationsApi.authConfig(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgNotificationTemplates(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgNotificationTemplates(organisationId),
    queryFn: () => organisationsApi.notificationTemplates(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgSessionSettings(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgSessionSettings(organisationId),
    queryFn: () => organisationsApi.sessionSettings(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgUserFields(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgUserFields(organisationId),
    queryFn: () => organisationsApi.userFields(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgKeys(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgKeys(organisationId),
    queryFn: () => organisationsApi.keys(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

/** Client types and their services; the same for every platform, so read once. */
export function useClientTypes() {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.clientTypes,
    queryFn: () => organisationsApi.clientTypes(platformSlug!),
    enabled: !!platformSlug,
    staleTime: Infinity,
  });
}

export function useOrgClientEffective(organisationId: number, clientKey: string | null) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgClientEffective(organisationId, clientKey ?? ""),
    queryFn: () => organisationsApi.clientEffective(platformSlug!, organisationId, clientKey!),
    enabled: !!platformSlug && clientKey !== null,
  });
}

export function useOrgClients(organisationId: number) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: queryKeys.orgClients(organisationId),
    queryFn: () => organisationsApi.clients(platformSlug!, organisationId),
    enabled: !!platformSlug && !!organisationId,
  });
}

export function useOrgClientLinks(organisationId: number, clientKey: string) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: [...queryKeys.orgClients(organisationId), "links", clientKey],
    queryFn: () => organisationsApi.clientLinks(platformSlug!, organisationId, clientKey),
    enabled: !!platformSlug && !!organisationId && !!clientKey,
  });
}

/** Session counts for the same filters as the list, across every page. */
export function useOrgSessionSummary(organisationId: number, filter: Pick<SessionListParams, "userId" | "clientKey"> = {}) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: [...queryKeys.orgSessions(organisationId, filter.userId), filter.clientKey ?? "all", "summary"],
    queryFn: () => sessionsApi.summary(platformSlug!, organisationId, filter),
    enabled: !!platformSlug && !!organisationId,
    refetchInterval: 30_000,
  });
}

export function useOrgSessions(organisationId: number, filter: SessionListParams = {}) {
  const platformSlug = usePlatformSlug();
  return useQuery({
    queryKey: [
      ...queryKeys.orgSessions(organisationId, filter.userId),
      filter.clientKey ?? "all",
      filter.page ?? 0,
      filter.size ?? 0,
    ],
    queryFn: () => sessionsApi.list(platformSlug!, organisationId, filter),
    enabled: !!platformSlug && !!organisationId,
    refetchInterval: 30_000, // auto-refresh every 30s
  });
}
