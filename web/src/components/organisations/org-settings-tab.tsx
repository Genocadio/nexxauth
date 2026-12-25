"use client";

import { useState } from "react";
import { Bell, KeyRound, Loader2, Timer, Trash2, X } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useNexxnotifyStatus } from "@/hooks/queries";
import type { OrgSettingsTabProps } from "./settings/types";
import { AuthConfigCard } from "./settings/auth-config-card";
import { DangerZoneCard } from "./settings/danger-zone-card";
import { IdentifiersCard } from "./settings/identifiers-card";
import { NotificationTemplatesCard } from "./settings/notification-templates-card";
import { SessionSettingsCard } from "./settings/session-settings-card";
import { VerificationFeaturesCard } from "./settings/verification-features-card";

export function OrgSettingsTab({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const [section, setSection] = useState("auth");
  const notifyStatus = useNexxnotifyStatus();
  const notifyAvailable = notifyStatus.data?.available === true;
  const notifyChecking = notifyStatus.isLoading;

  return (
    <Tabs value={section} onValueChange={setSection}>
      <TabsList>
        <TabsTrigger value="auth" className="gap-2">
          <KeyRound className="h-4 w-4" /> Auth & Security
        </TabsTrigger>
        <TabsTrigger value="notifications" className="gap-2" disabled={!notifyChecking && !notifyAvailable}>
          <Bell className="h-4 w-4" /> Notifications & Templates
          {!notifyChecking && !notifyAvailable ? <Badge variant="secondary" className="ml-1 text-[10px]">Unavailable</Badge> : null}
        </TabsTrigger>
        <TabsTrigger value="session" className="gap-2">
          <Timer className="h-4 w-4" /> Session
        </TabsTrigger>
        <TabsTrigger value="misc" className="gap-2">
          <Trash2 className="h-4 w-4" /> Miscellaneous
        </TabsTrigger>
      </TabsList>

      <TabsContent value="auth" className="mt-6 space-y-6">
        <IdentifiersCard platformSlug={platformSlug} organisationId={organisationId} />
        <VerificationFeaturesCard
          platformSlug={platformSlug}
          organisationId={organisationId}
          onNavigateToNotifications={() => { if (notifyAvailable) setSection("notifications"); }}
          nexxnotifyAvailable={notifyAvailable}
          nexxnotifyChecking={notifyChecking}
        />
        <AuthConfigCard platformSlug={platformSlug} organisationId={organisationId} />
      </TabsContent>

      <TabsContent value="notifications" className="mt-6 space-y-6">
        {notifyChecking ? (
          <Card><CardContent className="flex items-center gap-2 p-6 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" />Checking Nexxnotify service...</CardContent></Card>
        ) : notifyAvailable ? (
          <NotificationTemplatesCard platformSlug={platformSlug} organisationId={organisationId} />
        ) : (
          <Card className="border-destructive/30">
            <CardContent className="flex items-start gap-3 p-6">
              <X className="mt-0.5 h-5 w-5 text-destructive" />
              <div className="space-y-1">
                <p className="text-sm font-medium">Nexxnotify unavailable</p>
                <p className="text-sm text-muted-foreground">Notification templates and delivery features are disabled because the Nexxnotify service is not configured or not reachable.</p>
              </div>
            </CardContent>
          </Card>
        )}
      </TabsContent>

      <TabsContent value="session" className="mt-6">
        <SessionSettingsCard platformSlug={platformSlug} organisationId={organisationId} />
      </TabsContent>

      <TabsContent value="misc" className="mt-6">
        <DangerZoneCard platformSlug={platformSlug} organisationId={organisationId} />
      </TabsContent>
    </Tabs>
  );
}
