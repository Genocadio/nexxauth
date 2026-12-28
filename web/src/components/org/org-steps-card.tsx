"use client";

import { useState } from "react";
import { ListChecks, X } from "lucide-react";
import { dismissOrgStep } from "@/app/org/[platformSlug]/[organisationId]/actions";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import type { OrgAuthStep } from "@/types/api";

const LEVEL: Record<OrgAuthStep["level"], { label: string; className: string }> = {
  REQUIRED: { label: "Required", className: "border-destructive/30 bg-destructive/10 text-destructive" },
  REQUIRED_SOON: { label: "Required soon", className: "border-amber-500/30 bg-amber-500/10 text-amber-700 dark:text-amber-400" },
  RECOMMENDED: { label: "Suggested", className: "border-primary/30 bg-primary/10 text-primary" },
};

/**
 * What the organisation asks of this user, most pressing first, each with the
 * sentence the server wrote for it. Suggestions can be hidden for 30 days.
 * The steps themselves are done in the organisation's own app.
 */
export function OrgStepsCard({
  platformSlug,
  organisationId,
  steps,
}: {
  platformSlug: string;
  organisationId: number;
  steps: OrgAuthStep[];
}) {
  const [error, setError] = useState<string | null>(null);
  const [hiding, setHiding] = useState<string | null>(null);
  if (steps.length === 0) return null;

  const dismiss = async (action: OrgAuthStep["action"]) => {
    setHiding(action);
    setError(null);
    const result = await dismissOrgStep(platformSlug, organisationId, action);
    if (!result.ok) setError(result.error);
    setHiding(null);
  };

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <ListChecks className="h-4 w-4 text-primary" /> What to do
        </CardTitle>
        <CardDescription>Do these in your organisation&apos;s app.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-2">
        {steps.map((step) => (
          <div key={`${step.action}-${step.target?.addressId ?? ""}`} className="flex items-start gap-3 rounded-lg border p-3">
            <div className="min-w-0 flex-1 space-y-1">
              <Badge variant="outline" className={`text-[10px] ${LEVEL[step.level].className}`}>
                {LEVEL[step.level].label}
              </Badge>
              <p className="text-sm">{step.message}</p>
            </div>
            {step.dismissible ? (
              <Button
                variant="ghost"
                size="icon"
                aria-label="Hide this for 30 days"
                title="Hide for 30 days"
                disabled={hiding !== null}
                onClick={() => void dismiss(step.action)}
              >
                <X />
              </Button>
            ) : null}
          </div>
        ))}
        {error ? <p className="text-sm text-destructive">{error}</p> : null}
      </CardContent>
    </Card>
  );
}
