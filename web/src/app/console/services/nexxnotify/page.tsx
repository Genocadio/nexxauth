"use client";

import { Bell, CheckCircle2, Loader2, XCircle } from "lucide-react";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { FadeIn } from "@/components/shared/fade-in";
import { NotifyChannelSwitches } from "@/components/services/notify-channel-switches";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useNexxnotifyStatus } from "@/hooks/queries";

/**
 * NexxNotify for this platform: whether the service is reachable, and which
 * channels its organisations may send through. Providers (email and SMS
 * accounts) are set up once for everyone by the system owner.
 */
export default function NexxnotifyPlatformPage() {
  const status = useNexxnotifyStatus();
  const available = status.data?.available ?? false;

  return (
    <div className="space-y-6">
      <FadeIn>
        <div className="flex items-start justify-between gap-4">
          <div className="space-y-1">
            <Breadcrumbs items={[{ label: "Platform services", href: "/console/services" }, { label: "NexxNotify" }]} />
            <div className="flex items-center gap-3">
              <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-warning/10 text-warning">
                <Bell className="h-5 w-5" aria-hidden="true" />
              </div>
              <div>
                <h1 className="text-2xl font-semibold tracking-tight">NexxNotify</h1>
                <p className="text-sm text-muted-foreground">
                  Channels your organisations may send through. Each organisation&apos;s deliveries and templates are under its own NexxNotify tab.
                </p>
              </div>
            </div>
          </div>
          {status.isLoading ? (
            <Badge variant="secondary" className="gap-1"><Loader2 className="h-3 w-3 animate-spin" />Checking</Badge>
          ) : available ? (
            <Badge className="gap-1 bg-success text-white hover:bg-success dark:text-black"><CheckCircle2 className="h-3 w-3" />Service available</Badge>
          ) : (
            <Badge variant="destructive" className="gap-1"><XCircle className="h-3 w-3" />Service unavailable</Badge>
          )}
        </div>
      </FadeIn>

      <Card>
        <CardHeader>
          <CardTitle className="text-base">Channels</CardTitle>
          <CardDescription>
            Turn a channel off to stop every organisation on this platform sending through it. Channels marked
            &ldquo;Not allowed&rdquo; are withheld by the system owner, who also sets up the email and SMS providers.
          </CardDescription>
        </CardHeader>
        <CardContent>
          <NotifyChannelSwitches />
        </CardContent>
      </Card>
    </div>
  );
}
