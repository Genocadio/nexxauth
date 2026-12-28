"use client";

import { useState } from "react";
import { toast } from "sonner";
import { useQueryClient } from "@tanstack/react-query";
import { servicesApi } from "@/api/services";
import { Badge } from "@/components/ui/badge";
import { Switch } from "@/components/ui/switch";
import { usePlatformServices, usePlatformSlug } from "@/hooks/queries";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";
import { getErrorMessage } from "@/types/errors";

/**
 * The platform's own switch for each NexxNotify channel. A channel the system
 * owner has not allowed stays off and says so; providers are the system
 * owner's, so nothing here touches them.
 */
export function NotifyChannelSwitches({ compact = false }: { compact?: boolean }) {
  const platformSlug = usePlatformSlug();
  const services = usePlatformServices();
  const queryClient = useQueryClient();
  const [saving, setSaving] = useState<NotifyChannel | null>(null);

  if (!services.data) {
    return <p className="text-sm text-muted-foreground">{services.isError ? "Could not load channels." : "Loading channels…"}</p>;
  }
  if (!services.data.nexxnotifyEnabled) {
    return <p className="text-sm text-muted-foreground">NexxNotify is switched off for this platform by the system owner.</p>;
  }

  const toggle = async (channel: NotifyChannel, enabled: boolean) => {
    if (!platformSlug) return;
    setSaving(channel);
    try {
      const updated = await servicesApi.setNotifyChannel(platformSlug, channel, enabled);
      queryClient.setQueryData(["services", "platform", platformSlug], updated);
      toast.success(`${CHANNEL_META[channel].label} ${enabled ? "on" : "off"}`);
    } catch (e) {
      toast.error(getErrorMessage(e));
    } finally {
      setSaving(null);
    }
  };

  return (
    <div className={compact ? "space-y-2" : "grid gap-3 md:grid-cols-2"}>
      {services.data.notifyChannels.map(({ channel, allowed, enabled, systemReady }) => {
        const meta = CHANNEL_META[channel];
        const Icon = meta.icon;
        return (
          <label
            key={channel}
            className={compact ? "flex items-center justify-between gap-3 text-sm" : "flex items-start justify-between gap-4 rounded-lg border p-3"}
          >
            <span className="flex items-start gap-3">
              {compact ? null : <Icon className="mt-0.5 h-4 w-4 text-muted-foreground" aria-hidden="true" />}
              <span>
                <span className="block text-sm font-medium">{meta.label}</span>
                {compact ? null : <span className="block text-xs text-muted-foreground">{meta.description}</span>}
              </span>
            </span>
            <span className="flex items-center gap-2">
              {allowed ? null : <Badge variant="secondary">Not allowed</Badge>}
              {allowed && !systemReady ? (
                <Badge variant="outline" title="The system owner has not set up a provider for it in NexxNotify">Not set up</Badge>
              ) : null}
              <Switch
                checked={allowed && enabled}
                // Off and impossible to send: it cannot be turned on. On: it can always be turned off.
                disabled={!allowed || saving === channel || (!systemReady && !enabled)}
                onCheckedChange={(v) => void toggle(channel, v)}
                aria-label={`${meta.label} for this platform`}
              />
            </span>
          </label>
        );
      })}
    </div>
  );
}
