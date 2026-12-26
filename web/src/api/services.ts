import type { Schemas } from "@/types/schema";
import { get, put } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type { NotifyChannel } from "@/lib/notify-channels";

export type NexxnotifyStatus = Schemas["NexxnotifyStatusResponse"];
export type PlatformServices = Schemas["PlatformServicesResponse"];

/**
 * A platform's own view of its services. The shared NexxNotify setup
 * (providers, global channels) belongs to the system owner (`api/system.ts`);
 * a platform only turns the channels it is allowed on or off.
 */
export const servicesApi = {
  nexxnotifyStatus: (platformSlug: string) =>
    get<NexxnotifyStatus>(endpoints.services(platformSlug).nexxnotifyStatus, "platform"),

  platformServices: (platformSlug: string) =>
    get<PlatformServices>(endpoints.services(platformSlug).overview, "platform"),

  setNotifyChannel: (platformSlug: string, channel: NotifyChannel, enabled: boolean) =>
    put<PlatformServices>(endpoints.services(platformSlug).notifyChannel(channel), { enabled }, "platform"),
};
