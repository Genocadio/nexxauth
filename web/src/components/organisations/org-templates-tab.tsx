"use client";

import { Loader2, X } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { useNexxnotifyStatus } from "@/hooks/queries";
import { NotificationTemplatesCard } from "./settings/notification-templates-card";
import type { OrgSettingsTabProps } from "./settings/types";

/** NexxNotify › Templates: the messages this organisation's users receive. */
export function OrgTemplatesTab(scope: OrgSettingsTabProps) {
  const notifyStatus = useNexxnotifyStatus();

  if (notifyStatus.isLoading) {
    return (
      <Card>
        <CardContent className="flex items-center gap-2 p-6 text-sm text-muted-foreground">
          <Loader2 className="h-4 w-4 animate-spin" />
          Checking NexxNotify…
        </CardContent>
      </Card>
    );
  }
  if (notifyStatus.data?.available === true) return <NotificationTemplatesCard {...scope} />;
  return (
    <Card className="border-destructive/30">
      <CardContent className="flex items-start gap-3 p-6">
        <X className="mt-0.5 h-5 w-5 text-destructive" />
        <div className="space-y-1">
          <p className="text-sm font-medium">NexxNotify unavailable</p>
          <p className="text-sm text-muted-foreground">
            Templates can be edited once the NexxNotify service is configured and reachable.
          </p>
        </div>
      </CardContent>
    </Card>
  );
}
