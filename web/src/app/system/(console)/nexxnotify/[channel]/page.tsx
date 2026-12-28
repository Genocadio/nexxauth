"use client";

import { use, useState } from "react";
import Link from "next/link";
import { Pencil, Plus, Send, Star, Trash2 } from "lucide-react";
import { systemApi, type NotifyProfile } from "@/api/system";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { PageHeader } from "@/components/shared/page-header";
import { NotifyChannelState } from "@/components/system/notify-channel-state";
import { NotifyTestDialog } from "@/components/system/notify-test-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { Switch } from "@/components/ui/switch";
import { useNotifyChange, useSystemNotifyConfig } from "@/hooks/use-system";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";
import { channelFromParam, channelSummary, notifyPaths, type ChannelSummary } from "@/lib/notify-providers";
import { getErrorMessage } from "@/types/errors";

/** Second level: one channel, its switch and its provider accounts. */
export default function NotifyChannelPage({ params }: { params: Promise<{ channel: string }> }) {
  const channel = channelFromParam(use(params).channel);
  return channel ? <ChannelPage channel={channel} /> : <UnknownChannel />;
}

function ChannelPage({ channel }: { channel: NotifyChannel }) {
  const config = useSystemNotifyConfig();
  const meta = CHANNEL_META[channel];
  const summary = channelSummary(config.data, channel);
  const providerNames = Object.fromEntries((config.data?.provider_catalog ?? []).map((p) => [p.id, p.name]));
  const [testing, setTesting] = useState<{ profile?: NotifyProfile } | null>(null);
  const [removing, setRemoving] = useState<NotifyProfile | null>(null);

  const setChannel = useNotifyChange(
    (on: boolean) => systemApi.setNotifyChannel(channel, on),
    (on) => `${meta.label} ${on ? "on" : "off"} for every platform`,
  );
  const makeDefault = useNotifyChange(
    (profile: NotifyProfile) => systemApi.saveNotifyProfile({ ...profile, is_default: true, enabled: true }),
    (profile) => `${profile.name} now sends ${meta.label.toLowerCase()}`,
  );
  const remove = useNotifyChange(
    (profile: NotifyProfile) => systemApi.deleteNotifyProfile(profile.id),
    (profile) => `${profile.name} removed`,
  );

  return (
    <>
      <Breadcrumbs items={[{ label: "NexxNotify", href: notifyPaths.overview }, { label: meta.label }]} />
      <PageHeader
        title={meta.label}
        description={meta.description}
        actions={
          <Button variant="outline" disabled={!summary.hasProvider} onClick={() => setTesting({})}
            title={summary.hasProvider ? undefined : "Add a provider first"}>
            <Send />
            Send test
          </Button>
        }
      />
      {config.isError ? <p className="mb-4 text-sm text-destructive">{getErrorMessage(config.error)}</p> : null}

      <div className="space-y-6">
        <Card>
          <CardContent className="flex flex-col gap-4 p-5 sm:flex-row sm:items-center sm:justify-between">
            <div className="space-y-1">
              <div className="flex items-center gap-2">
                <span className="font-medium">Send {meta.label.toLowerCase()} for every platform</span>
                {config.data ? <NotifyChannelState state={summary.state} /> : null}
              </div>
              <p className="text-sm text-muted-foreground">{statusLine(summary, meta.label)}</p>
            </div>
            <Switch
              checked={summary.on}
              // NexxNotify refuses to turn on a channel nothing can send; it can always be turned off.
              disabled={!config.data || setChannel.isPending || (!summary.hasProvider && !summary.on)}
              aria-label={`Send ${meta.label.toLowerCase()} for every platform`}
              onCheckedChange={(on) => setChannel.mutate(on)}
            />
          </CardContent>
        </Card>

        <Card>
          <CardHeader className="flex-row items-start justify-between space-y-0">
            <div className="space-y-1">
              <CardTitle className="text-base">Providers</CardTitle>
              <CardDescription>
                The accounts {meta.label.toLowerCase()} is sent with. The default one sends; the others are spares you
                can switch to.
              </CardDescription>
            </div>
            {summary.providers.length > 0 ? (
              <Button asChild size="sm">
                <Link href={notifyPaths.newProvider(channel)}>
                  <Plus />
                  Add provider
                </Link>
              </Button>
            ) : null}
          </CardHeader>
          <CardContent>
            {!config.data ? (
              <div className="space-y-2">
                <Skeleton className="h-14 w-full" />
                <Skeleton className="h-14 w-full" />
              </div>
            ) : summary.providers.length === 0 ? (
              <EmptyState
                icon={meta.icon}
                title={`No ${meta.label.toLowerCase()} provider yet`}
                description="Add the account that sends, test it, then switch the channel on."
                action={
                  <Button asChild>
                    <Link href={notifyPaths.newProvider(channel)}>
                      <Plus />
                      Add provider
                    </Link>
                  </Button>
                }
              />
            ) : (
              <ul className="divide-y rounded-lg border">
                {summary.providers.map((profile) => {
                  const sends = summary.sender?.id === profile.id;
                  return (
                    <li key={profile.id} className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between">
                      <Link href={notifyPaths.provider(channel, profile.id)} className="min-w-0 space-y-1 hover:underline-offset-4">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-medium">{profile.name}</span>
                          {sends ? <Badge variant="outline" className="border-primary/30 bg-primary/10 text-primary">Sends</Badge> : null}
                          {profile.is_default && !sends ? <Badge variant="secondary">Default</Badge> : null}
                          {!profile.enabled ? <Badge variant="outline" className="text-muted-foreground">Disabled</Badge> : null}
                        </div>
                        <p className="text-xs text-muted-foreground">{providerNames[profile.provider] ?? profile.provider}</p>
                      </Link>
                      <div className="flex flex-wrap items-center gap-1">
                        <Button variant="ghost" size="sm" onClick={() => setTesting({ profile })}>
                          <Send />
                          Test
                        </Button>
                        {!sends ? (
                          <Button variant="ghost" size="sm" disabled={makeDefault.isPending} onClick={() => makeDefault.mutate(profile)}>
                            <Star />
                            Make default
                          </Button>
                        ) : null}
                        <Button variant="ghost" size="sm" asChild>
                          <Link href={notifyPaths.provider(channel, profile.id)}>
                            <Pencil />
                            Edit
                          </Link>
                        </Button>
                        <Button variant="ghost" size="icon" aria-label={`Remove ${profile.name}`} onClick={() => setRemoving(profile)}>
                          <Trash2 className="text-destructive" />
                        </Button>
                      </div>
                    </li>
                  );
                })}
              </ul>
            )}
          </CardContent>
        </Card>
      </div>

      {testing ? (
        <NotifyTestDialog channel={channel} profile={testing.profile} open onOpenChange={(open) => !open && setTesting(null)} />
      ) : null}
      <ConfirmDialog
        open={removing !== null}
        onOpenChange={(open) => !open && setRemoving(null)}
        title={`Remove ${removing?.name ?? "provider"}?`}
        description={
          removing && summary.sender?.id === removing.id && summary.providers.filter((p) => p.enabled).length === 1
            ? `It is the only account sending ${meta.label.toLowerCase()}: the channel switches off until you add another.`
            : "Its settings and credentials are deleted from NexxNotify."
        }
        confirmLabel="Remove"
        pending={remove.isPending}
        onConfirm={async () => {
          if (removing) await remove.mutateAsync(removing).catch(() => undefined);
          setRemoving(null);
        }}
      />
    </>
  );
}

/** A link to a channel NexxNotify does not have. */
function UnknownChannel() {
  return (
    <>
      <Breadcrumbs items={[{ label: "NexxNotify", href: notifyPaths.overview }, { label: "Unknown channel" }]} />
      <p className="text-sm text-muted-foreground">
        There is no such channel. <Link href={notifyPaths.overview} className="text-primary hover:underline">Back to the channels</Link>
      </p>
    </>
  );
}

function statusLine(summary: ChannelSummary, label: string): string {
  switch (summary.state) {
    case "not-set-up":
      return `Add a provider and enable it, then switch ${label.toLowerCase()} on.`;
    case "off":
      return `Off: nothing is sent by ${label.toLowerCase()}, for any platform.`;
    case "on":
      return summary.sender
        ? `On: platforms you allow send with ${summary.sender.name}.`
        : "On: sent with NexxNotify's own environment settings.";
  }
}
