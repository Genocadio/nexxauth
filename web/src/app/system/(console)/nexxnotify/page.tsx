"use client";

import Link from "next/link";
import { ChevronRight } from "lucide-react";
import { PageHeader } from "@/components/shared/page-header";
import { NotifyChannelState } from "@/components/system/notify-channel-state";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useSystemNotifyConfig } from "@/hooks/use-system";
import { CHANNEL_META, NOTIFY_CHANNELS } from "@/lib/notify-channels";
import { channelSummary, notifyPaths } from "@/lib/notify-providers";
import { getErrorMessage } from "@/types/errors";

/**
 * NexxNotify's shared setup, first level: the channels and how each stands.
 * A channel opens its own page, with its provider accounts.
 */
export default function SystemNexxnotifyPage() {
  const config = useSystemNotifyConfig();

  return (
    <>
      <PageHeader
        title="NexxNotify"
        description="The channels every platform sends through. Open one to set up its providers and switch it on; each platform then uses the channels you allow it."
      />
      {config.isError ? <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p> : null}
      <div className="grid gap-4 sm:grid-cols-2">
        {NOTIFY_CHANNELS.map((channel) => {
          const meta = CHANNEL_META[channel];
          const Icon = meta.icon;
          const summary = channelSummary(config.data, channel);
          return (
            <Link key={channel} href={notifyPaths.channel(channel)} className="group rounded-xl focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
              <Card className="h-full transition-colors group-hover:border-primary/40 group-hover:bg-muted/30">
                <CardContent className="flex items-start gap-4 p-5">
                  <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-primary/10 text-primary">
                    <Icon className="h-5 w-5" aria-hidden="true" />
                  </span>
                  <div className="min-w-0 flex-1 space-y-1.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium">{meta.label}</span>
                      {config.data ? <NotifyChannelState state={summary.state} /> : <Skeleton className="h-5 w-16" />}
                    </div>
                    <p className="text-xs text-muted-foreground">{meta.description}</p>
                    {config.data ? (
                      <p className="text-xs text-muted-foreground">
                        {summary.providers.length === 0
                          ? "No provider yet"
                          : `${summary.providers.length} ${summary.providers.length === 1 ? "provider" : "providers"}`}
                        {summary.sender ? ` · sends with ${summary.sender.name}` : ""}
                      </p>
                    ) : null}
                  </div>
                  <ChevronRight className="mt-2 h-4 w-4 shrink-0 text-muted-foreground transition-transform group-hover:translate-x-0.5" aria-hidden="true" />
                </CardContent>
              </Card>
            </Link>
          );
        })}
      </div>
    </>
  );
}
