"use client";

import { useMemo, useState } from "react";
import { toast } from "sonner";
import { systemApi, type NotifyProfile } from "@/api/system";
import { PageHeader } from "@/components/shared/page-header";
import { NotifyProviderCard } from "@/components/system/notify-provider-card";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { useNotifyChange, useSystemNotifyConfig } from "@/hooks/use-system";
import { CHANNEL_META, NOTIFY_CHANNELS, notifyApiName, type NotifyChannel } from "@/lib/notify-channels";
import {
  NO_DRAFTS, addDraftProfile, editProfile, forgetDraft, shownProfiles, type ProfileDrafts, type ShownProfile,
} from "@/lib/notify-profile-drafts";
import { getErrorMessage } from "@/types/errors";

/**
 * NexxNotify's shared setup: the provider accounts and channels every platform
 * sends through. Each platform then chooses among the channels it is allowed.
 */
export default function SystemNexxnotifyPage() {
  const config = useSystemNotifyConfig();
  const [drafts, setDrafts] = useState<ProfileDrafts>(NO_DRAFTS);
  const [nextDraft, setNextDraft] = useState(1);
  const [busy, setBusy] = useState<string | null>(null);
  const server = useMemo(() => config.data?.profiles ?? [], [config.data]);
  const catalog = config.data?.provider_catalog ?? [];
  const setChannel = useNotifyChange((v: { channel: NotifyChannel; on: boolean }) => systemApi.setNotifyChannel(v.channel, v.on),
    (v) => `${CHANNEL_META[v.channel].label} ${v.on ? "on" : "off"} for every platform`);

  const byChannel = useMemo(() => {
    const map: Record<string, ShownProfile[]> = {};
    for (const shown of shownProfiles(server, drafts)) (map[shown.profile.channel] ??= []).push(shown);
    return map;
  }, [server, drafts]);

  const run = async (label: string, work: () => Promise<unknown>, done: string, key?: string) => {
    setBusy(label);
    try {
      await work();
      await config.refetch();
      if (key) setDrafts((d) => forgetDraft(d, key));
      toast.success(done);
    } catch (e) {
      toast.error(getErrorMessage(e));
    } finally {
      setBusy(null);
    }
  };

  const add = (channel: NotifyChannel) => {
    const provider = catalog.find((p) => p.channels.includes(notifyApiName(channel)))?.id ?? "smtp";
    const profile: NotifyProfile = { id: "", scope: "global", channel: notifyApiName(channel) as NotifyProfile["channel"],
      provider, name: `${provider} ${notifyApiName(channel)}`, config: {}, enabled: true, is_default: false };
    setDrafts((d) => addDraftProfile(d, `new:${nextDraft}`, profile));
    setNextDraft((n) => n + 1);
  };

  const testSend = (channel: NotifyChannel) => {
    const to = window.prompt(`Send a ${CHANNEL_META[channel].label} test to (address or number):`);
    if (!to) return;
    void run(`test:${channel}`, async () => {
      const res = await systemApi.testSend(channel, to);
      if (res.status !== "sent") throw new Error(res.error || `Test failed (${res.status})`);
    }, `${CHANNEL_META[channel].label} test sent`);
  };

  if (config.isError) {
    return (
      <>
        <PageHeader title="NexxNotify" description="Providers and channels shared by every platform." />
        <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p>
      </>
    );
  }

  return (
    <>
      <PageHeader title="NexxNotify" description="Providers and channels shared by every platform. Each platform then switches the channels you allow it." />
      <Card>
        <CardHeader>
          <CardTitle className="text-base">Channels</CardTitle>
          <CardDescription>A channel switched off here sends nothing for any platform.</CardDescription>
        </CardHeader>
        <CardContent className="grid gap-3 md:grid-cols-2">
          {NOTIFY_CHANNELS.map((ch) => {
            const on = config.data?.channels.find((c) => c.channel === notifyApiName(ch))?.enabled ?? false;
            return (
              <div key={ch} className="flex items-center justify-between gap-3 rounded-lg border p-3">
                <span className="text-sm font-medium">{CHANNEL_META[ch].label}</span>
                <span className="flex items-center gap-2">
                  <Button variant="ghost" size="sm" disabled={!on || busy === `test:${ch}`} onClick={() => testSend(ch)}>Test</Button>
                  <Switch checked={on} disabled={!config.data || setChannel.isPending} aria-label={`${CHANNEL_META[ch].label} for every platform`}
                    onCheckedChange={(v) => setChannel.mutate({ channel: ch, on: v })} />
                </span>
              </div>
            );
          })}
        </CardContent>
      </Card>
      {config.data ? NOTIFY_CHANNELS.map((ch) => (
        <NotifyProviderCard key={ch} channel={ch} profiles={byChannel[notifyApiName(ch)] ?? []} catalog={catalog} busy={busy}
          onAdd={() => add(ch)}
          onEdit={(key, update) => setDrafts((d) => editProfile(d, server, key, update))}
          onSave={(shown) => void run(`save:${shown.key}`, () => systemApi.saveNotifyProfile(shown.profile), "Provider saved", shown.key)}
          onRemove={(shown) => shown.saved
            ? void run(`delete:${shown.key}`, () => systemApi.deleteNotifyProfile(shown.profile.id), "Provider removed", shown.key)
            : setDrafts((d) => forgetDraft(d, shown.key))} />
      )) : null}
    </>
  );
}
