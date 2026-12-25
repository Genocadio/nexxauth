"use client";

import { useEffect, useState } from "react";
import { Loader2, Timer } from "lucide-react";
import { ErrorState } from "@/components/shared/error-state";
import { FormField } from "@/components/shared/form-field";
import { TableSkeleton } from "@/components/shared/loading";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useUpdateOrgSessionSettings } from "@/hooks/mutations";
import { useOrgSessionSettings } from "@/hooks/queries";
import { sessionSettingsSchema } from "@/lib/validation";
import { decomposeDuration, formatDuration, toSeconds, type DurationUnit } from "@/lib/constants";
import type { OrgSettingsTabProps } from "./types";
import { DurationInput } from "./duration-input";

// ---------------------------------------------------------------------------
// Session: token lifetimes
// ---------------------------------------------------------------------------

export function SessionSettingsCard({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const settings = useOrgSessionSettings(organisationId);
  const update = useUpdateOrgSessionSettings(platformSlug, organisationId);

  const [maxSessions, setMaxSessions] = useState(5);
  const [access, setAccess] = useState({ value: 15, unit: "minutes" as DurationUnit });
  const [refresh, setRefresh] = useState({ value: 7, unit: "days" as DurationUnit });
  const [errors, setErrors] = useState<{ access?: string; refresh?: string; sessions?: string }>({});
  const [submitError, setSubmitError] = useState<string | null>(null);

  /* eslint-disable react-hooks/set-state-in-effect */
  useEffect(() => {
    if (settings.data) {
      setMaxSessions(settings.data.maxSessionsPerUser);
      setAccess(decomposeDuration(settings.data.accessTokenTtlSeconds));
      setRefresh(decomposeDuration(settings.data.refreshTokenTtlSeconds));
      setErrors({});
      setSubmitError(null);
    }
  }, [settings.data]);
  /* eslint-enable react-hooks/set-state-in-effect */

  if (settings.isLoading) return <TableSkeleton rows={4} columns={2} />;
  if (settings.isError) return <ErrorState error={settings.error} onRetry={() => settings.refetch()} />;

  const submit = async () => {
    const payload = {
      accessTokenTtlSeconds: toSeconds(access.value, access.unit),
      refreshTokenTtlSeconds: toSeconds(refresh.value, refresh.unit),
      maxSessionsPerUser: maxSessions,
    };
    if (access.value < 1) {
      setErrors({ access: "Value must be at least 1" });
      return;
    }
    if (refresh.value < 1) {
      setErrors({ refresh: "Value must be at least 1" });
      return;
    }
    const parsed = sessionSettingsSchema.safeParse(payload);
    if (!parsed.success) {
      const next: { access?: string; refresh?: string } = {};
      for (const issue of parsed.error.issues) {
        const key = issue.path[0];
        if (key === "accessTokenTtlSeconds") {
          next.access = issue.message;
        } else if (key === "refreshTokenTtlSeconds") {
          next.refresh = issue.message;
        }
      }
      setErrors(next);
      return;
    }
    setErrors({});
    setSubmitError(null);
    await update.mutateAsync(payload);
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <Timer className="h-4 w-4 text-primary" /> Session settings
        </CardTitle>
        <CardDescription>
          Token lifetimes and concurrent sessions for this organisation&apos;s users.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
          className="space-y-4"
        >
          <DurationInput
            label="Access token lifetime"
            htmlFor="ss-access"
            value={access.value}
            unit={access.unit}
            onValueChange={(value) => setAccess((p) => ({ ...p, value }))}
            onUnitChange={(unit) => setAccess((p) => ({ ...p, unit }))}
            error={errors.access}
            hint={`${formatDuration(toSeconds(access.value, access.unit))} (max 24 hrs)`}
          />
          <DurationInput
            label="Refresh token lifetime"
            htmlFor="ss-refresh"
            value={refresh.value}
            unit={refresh.unit}
            onValueChange={(value) => setRefresh((p) => ({ ...p, value }))}
            onUnitChange={(unit) => setRefresh((p) => ({ ...p, unit }))}
            error={errors.refresh}
            hint={`${formatDuration(toSeconds(refresh.value, refresh.unit))} (max 365 days)`}
          />
          <FormField
            label="Max sessions per user"
            htmlFor="ss-sessions"
            error={errors.sessions}
            hint="Oldest sessions are evicted when the limit is reached"
          >
            <Input
              id="ss-sessions"
              type="number"
              min={1}
              max={100}
              value={maxSessions}
              onChange={(e) => setMaxSessions(Number(e.target.value))}
            />
          </FormField>
          {submitError ? (
            <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
              {submitError}
            </p>
          ) : null}
          <div className="flex justify-end">
            <Button type="submit" disabled={update.isPending} className="gap-2">
              {update.isPending ? <Loader2 className="animate-spin" /> : null}
              Save settings
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
