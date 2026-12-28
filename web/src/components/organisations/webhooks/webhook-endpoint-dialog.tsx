"use client";

import { useState } from "react";
import { Loader2 } from "lucide-react";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useAddWebhookEndpoint, useUpdateWebhookEndpoint } from "@/hooks/use-webhooks";
import {
  groupBlockedReason,
  WEBHOOK_GROUPS,
  type WebhookEndpoint,
  type WebhookEndpoints,
  type WebhookEventGroup,
} from "@/lib/webhook-endpoints";
import { getErrorMessage } from "@/types/errors";

interface WebhookEndpointDialogProps {
  organisationId: number;
  list: WebhookEndpoints;
  /** The endpoint to edit; null adds one. */
  editing: WebhookEndpoint | null;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

const HTTPS_URL = /^https:\/\/[^\s/$.?#].[^\s]*$/i;

/** Adds an endpoint, or changes one: its name, URL and the event groups it gets. */
export function WebhookEndpointDialog(props: WebhookEndpointDialogProps) {
  // Keyed so the form starts from the endpoint each time it opens.
  return props.open ? <EndpointForm key={props.editing?.id ?? "new"} {...props} /> : null;
}

function EndpointForm({ organisationId, list, editing, open, onOpenChange }: WebhookEndpointDialogProps) {
  const add = useAddWebhookEndpoint(organisationId);
  const update = useUpdateWebhookEndpoint(organisationId);
  const [name, setName] = useState(editing?.name ?? "");
  const [url, setUrl] = useState(editing?.url ?? "");
  const [groups, setGroups] = useState<WebhookEventGroup[]>(editing?.groups ?? []);
  const [error, setError] = useState<string | null>(null);
  const pending = add.isPending || update.isPending;

  const urlError = url && !HTTPS_URL.test(url) ? "Enter an https:// URL" : undefined;
  const ready = url !== "" && !urlError && groups.length > 0 && name.length <= 60;

  const toggle = (group: WebhookEventGroup, on: boolean) =>
    setGroups((current) => (on ? [...current, group] : current.filter((g) => g !== group)));

  const submit = async () => {
    setError(null);
    const body = { name: name.trim() || undefined, url, groups };
    try {
      if (editing) {
        await update.mutateAsync({ endpointId: editing.id, body });
      } else {
        await add.mutateAsync(body);
      }
      onOpenChange(false);
    } catch (e) {
      setError(getErrorMessage(e));
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !pending && onOpenChange(next)}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{editing ? `Edit ${editing.name}` : "Add an endpoint"}</DialogTitle>
          <DialogDescription>
            Events are posted here, signed with this organisation&apos;s key. Each group goes to at most{" "}
            {list.maxPerGroup} endpoints.
          </DialogDescription>
        </DialogHeader>
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (ready) void submit();
          }}
        >
          <FormField label="Name" htmlFor="endpoint-name" hint="Optional; defaults to the URL's host">
            <Input
              id="endpoint-name"
              value={name}
              maxLength={60}
              placeholder="Billing service"
              onChange={(e) => setName(e.target.value)}
            />
          </FormField>
          <FormField label="URL" htmlFor="endpoint-url" error={urlError}>
            <Input
              id="endpoint-url"
              type="url"
              inputMode="url"
              value={url}
              placeholder="https://api.example.com/webhooks/nexx"
              className="font-mono text-[13px]"
              onChange={(e) => setUrl(e.target.value.trim())}
            />
          </FormField>
          <fieldset className="space-y-2">
            <legend className="mb-1 text-sm font-medium">Events</legend>
            {WEBHOOK_GROUPS.map(({ group, label, hint }) => {
              const checked = groups.includes(group);
              const blocked = checked ? null : groupBlockedReason(list, group, editing?.id);
              const id = `endpoint-group-${group}`;
              return (
                <div key={group} className="flex items-start gap-3 rounded-md border px-3 py-2">
                  <Checkbox
                    id={id}
                    checked={checked}
                    disabled={!!blocked}
                    onCheckedChange={(value) => toggle(group, value === true)}
                    className="mt-0.5"
                  />
                  <div className="space-y-0.5">
                    <Label htmlFor={id} className={blocked ? "text-muted-foreground" : undefined}>
                      {label}
                    </Label>
                    <p className="text-xs text-muted-foreground">{blocked ?? hint}</p>
                  </div>
                </div>
              );
            })}
          </fieldset>
          {error ? <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p> : null}
          <DialogFooter>
            <Button type="button" variant="outline" disabled={pending} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={!ready || pending} className="gap-2">
              {pending ? <Loader2 className="animate-spin" /> : null}
              {editing ? "Save" : "Add endpoint"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
