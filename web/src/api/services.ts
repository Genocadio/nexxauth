import type { Schemas } from "@/types/schema";
import { get, post, put, del } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";

export type NexxnotifyStatus = Schemas["NexxnotifyStatusResponse"];

export type NotifyChannelSetting = { channel: string; enabled: boolean };
export type NotifyProfile = {
  id: string;
  scope: "global" | "tenant";
  tenant_id?: string | null;
  channel: "email" | "sms" | "whatsapp" | "push";
  provider: string;
  name: string;
  config: Record<string, string>;
  enabled: boolean;
  is_default: boolean;
};
export type NotifyProviderCatalog = { id: string; name: string; channels: string[]; fields: string[] };
export type NotifyTenantPolicy = { tenant_id: string; allow_tenant_envs: boolean };
export type NotifyConfigSnapshot = {
  scope: "global" | "tenant";
  tenant_id?: string | null;
  policy?: NotifyTenantPolicy;
  channels: NotifyChannelSetting[];
  profiles: NotifyProfile[];
  provider_catalog: NotifyProviderCatalog[];
};

export const servicesApi = {
  nexxnotifyStatus: (platformSlug: string) =>
    get<NexxnotifyStatus>(endpoints.services(platformSlug).nexxnotifyStatus, "platform"),

  getNexxnotifyConfig: (platformSlug: string, params?: { scope?: "global" | "tenant"; tenant_id?: string }) => {
    const qs = new URLSearchParams();
    if (params?.scope) qs.set("scope", params.scope);
    if (params?.tenant_id) qs.set("tenant_id", params.tenant_id);
    const base = endpoints.services(platformSlug).nexxnotifyAdminConfig;
    return get<NotifyConfigSnapshot>(qs.toString() ? `${base}?${qs.toString()}` : base, "platform");
  },

  putNexxnotifyChannel: (platformSlug: string, channel: string, body: { scope: "global" | "tenant"; tenant_id?: string; enabled: boolean }) =>
    put<{ ok: boolean }>(endpoints.services(platformSlug).nexxnotifyAdminChannel(channel), body, "platform"),

  upsertNexxnotifyProfile: (platformSlug: string, body: Partial<NotifyProfile> & { scope: "global"|"tenant"; channel: string; provider: string; name: string; config: Record<string,string>; enabled: boolean; is_default: boolean; tenant_id?: string | null; id?: string }) =>
    post<{ ok: boolean; id: string }>(endpoints.services(platformSlug).nexxnotifyAdminProfiles, body, "platform"),

  deleteNexxnotifyProfile: (platformSlug: string, id: string, params?: { scope?: "global"|"tenant"; tenant_id?: string }) => {
    const qs = new URLSearchParams();
    if (params?.scope) qs.set("scope", params.scope);
    if (params?.tenant_id) qs.set("tenant_id", params.tenant_id);
    const base = endpoints.services(platformSlug).nexxnotifyAdminProfile(id);
    return del<{ ok: boolean }>(qs.toString() ? `${base}?${qs.toString()}` : base, "platform");
  },

  getTenantNotifyPolicy: (platformSlug: string, tenantId: string) =>
    get<NotifyTenantPolicy>(endpoints.services(platformSlug).nexxnotifyTenantPolicy(tenantId), "platform"),

  putTenantNotifyPolicy: (platformSlug: string, tenantId: string, body: { allow_tenant_envs: boolean }) =>
    put<NotifyTenantPolicy>(endpoints.services(platformSlug).nexxnotifyTenantPolicy(tenantId), body, "platform"),
};
