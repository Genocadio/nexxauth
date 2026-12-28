"use client";

import { systemApi, type PlatformServiceName, type SystemPlatformDetail } from "@/api/system";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { usePlatformChange } from "@/hooks/use-system";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";

const SERVICES: { id: PlatformServiceName; label: string; description: string }[] = [
  { id: "NEXXNOTIFY", label: "NexxNotify", description: "Email, SMS, WhatsApp and push for the platform's organisations." },
  { id: "NEXXPAY", label: "NexxPay", description: "Mobile money and card payments." },
];

/** The platform's services, and which NexxNotify channels it may use. */
export function PlatformServicesCard({ slug, detail }: { slug: string; detail: SystemPlatformDetail }) {
  const service = usePlatformChange(slug, (v: { id: PlatformServiceName; on: boolean }) => systemApi.setService(slug, v.id, v.on),
    (v) => `${v.id === "NEXXPAY" ? "NexxPay" : "NexxNotify"} ${v.on ? "on" : "off"}`);
  const channel = usePlatformChange(slug, (v: { channel: NotifyChannel; allowed: boolean }) =>
    systemApi.setChannelAccess(slug, v.channel, v.allowed),
  (v) => `${CHANNEL_META[v.channel].label} ${v.allowed ? "allowed" : "withheld"}`);
  const { services } = detail;
  const enabled = { NEXXNOTIFY: services.nexxnotifyEnabled, NEXXPAY: services.nexxpayEnabled };

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Services</CardTitle>
        <CardDescription>NexxAuth is always on. Switching a service off stops every organisation of this platform using it.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {SERVICES.map((s) => (
          <label key={s.id} className="flex items-start justify-between gap-4 rounded-lg border p-3">
            <span>
              <span className="block text-sm font-medium">{s.label}</span>
              <span className="block text-xs text-muted-foreground">{s.description}</span>
            </span>
            <Switch checked={enabled[s.id]} disabled={service.isPending} aria-label={s.label}
              onCheckedChange={(on) => service.mutate({ id: s.id, on })} />
          </label>
        ))}
        <div className="space-y-2">
          <p className="text-sm font-medium">NexxNotify channels this platform may use</p>
          {services.notifyChannels.map((c) => (
            <label key={c.channel} className="flex items-center justify-between gap-3 text-sm">
              <span className="flex items-center gap-2">
                {CHANNEL_META[c.channel].label}
                {c.allowed && !c.enabled ? <Badge variant="secondary">Off by the platform</Badge> : null}
                {c.systemReady ? null : <Badge variant="outline" title="Set up a provider for it on the NexxNotify page">Not set up in NexxNotify</Badge>}
              </span>
              <Switch checked={c.allowed} disabled={channel.isPending || !services.nexxnotifyEnabled}
                aria-label={`Allow ${CHANNEL_META[c.channel].label}`}
                onCheckedChange={(allowed) => channel.mutate({ channel: c.channel, allowed })} />
            </label>
          ))}
        </div>
      </CardContent>
    </Card>
  );
}
