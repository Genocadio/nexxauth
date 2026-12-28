"use client";

import { useState } from "react";
import { ChevronDown } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useWebhookEvents } from "@/hooks/use-webhooks";
import { groupLabel } from "@/lib/webhook-endpoints";
import { getErrorMessage } from "@/types/errors";

/** What each event means and what its data holds, for whoever writes the receiver. */
export function WebhookEventsCard({ organisationId }: { organisationId: number }) {
  const [open, setOpen] = useState(false);
  const events = useWebhookEvents(organisationId);

  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between gap-3">
        <div>
          <CardTitle className="text-base">Event reference</CardTitle>
          <CardDescription>
            Each body is <code className="font-mono text-xs">{"{version, id, event, createdAt, data}"}</code>
            {events.data ? ` (version ${events.data.version})` : ""}. Ignore events and fields you do not know.
          </CardDescription>
        </div>
        <Button variant="ghost" size="sm" className="gap-1" aria-expanded={open} onClick={() => setOpen(!open)}>
          {open ? "Hide" : "Show"} <ChevronDown className={open ? "rotate-180 transition" : "transition"} />
        </Button>
      </CardHeader>
      {open ? (
        <CardContent className="space-y-3">
          {events.error ? <p className="text-sm text-destructive">{getErrorMessage(events.error)}</p> : null}
          {events.data?.events.map((e) => (
            <div key={e.event} className="space-y-1 rounded-lg border p-3">
              <div className="flex flex-wrap items-center gap-2">
                <code className="font-mono text-xs font-medium">{e.event}</code>
                {e.group ? <Badge variant="secondary" className="text-[11px]">{groupLabel(e.group)}</Badge> : null}
              </div>
              <p className="text-sm text-muted-foreground">{e.description}</p>
              <dl className="grid gap-x-3 gap-y-0.5 text-xs sm:grid-cols-[auto_1fr]">
                {e.data.map((f) => (
                  <div key={f.name} className="contents">
                    <dt className="font-mono">
                      {f.name}
                      <span className="text-muted-foreground">
                        : {f.type}
                        {f.optional ? "?" : ""}
                      </span>
                    </dt>
                    <dd className="text-muted-foreground">{f.description}</dd>
                  </div>
                ))}
              </dl>
            </div>
          ))}
        </CardContent>
      ) : null}
    </Card>
  );
}
