"use client";

import { ShieldCheck } from "lucide-react";
import { systemApi, type SystemPlatformDetail } from "@/api/system";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { usePlatformChange } from "@/hooks/use-system";

/**
 * The platform's sign-in rule for its super users: two-step sign-in
 * required (their authenticator app, else an emailed code), and how many
 * of them already use it.
 */
export function PlatformSignInCard({ slug, detail }: { slug: string; detail: SystemPlatformDetail }) {
  const change = usePlatformChange(slug, (required: boolean) => systemApi.setSuperUserTwoStep(slug, required),
    (required) => required ? "Super users must now sign in in two steps" : "Two-step sign-in is optional again");
  const superUsers = detail.members.filter((m) => m.role === "SUPER_USER");
  const without = superUsers.filter((m) => m.twoStep === "NONE").length;

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <ShieldCheck className="h-4 w-4 text-primary" /> Super user sign-in
        </CardTitle>
        <CardDescription>
          {superUsers.length - without} of {superUsers.length} super user{superUsers.length === 1 ? "" : "s"} use
          two-step sign-in.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-2">
        <div className="flex items-center justify-between gap-4">
          <Label htmlFor="super-user-two-step" className="font-normal">Require two-step sign-in for super users</Label>
          <Switch
            id="super-user-two-step"
            checked={detail.superUserTwoStepRequired}
            disabled={change.isPending}
            onCheckedChange={(required) => change.mutate(required)}
          />
        </div>
        <p className="text-xs text-muted-foreground">
          From their next sign-in. Those without an authenticator app get an emailed code, so NexxNotify must be able
          to send email: if it cannot, they cannot sign in until it can.
        </p>
      </CardContent>
    </Card>
  );
}
