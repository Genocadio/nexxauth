"use client";

import { Send } from "lucide-react";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useForm } from "@/hooks/use-form";
import { useUpdateOrganisation } from "@/hooks/mutations";
import { useSendTestWebhook } from "@/hooks/use-webhooks";
import { webhookReceiverSchema } from "@/lib/validation";

interface WebhookReceiverCardProps {
  platformSlug: string;
  organisationId: number;
  webhookUrl: string | null;
  canEdit: boolean;
}

/** Where the organisation's events are posted, and a test event to check it. */
export function WebhookReceiverCard({ platformSlug, organisationId, webhookUrl, canEdit }: WebhookReceiverCardProps) {
  const update = useUpdateOrganisation(platformSlug, organisationId);
  const sendTest = useSendTestWebhook(organisationId);
  const form = useForm(webhookReceiverSchema, { webhookUrl: webhookUrl ?? "" });
  const unchanged = form.values.webhookUrl.trim() === (webhookUrl ?? "");

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Receiver</CardTitle>
        <CardDescription>
          Events are posted here, signed with this organisation&apos;s key. Leave it empty to stop them; payment events
          are only ever sent to this URL.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form
          className="flex flex-col gap-3 sm:flex-row sm:items-start"
          onSubmit={form.handleSubmit((values) => update.mutateAsync({ webhookUrl: values.webhookUrl }))}
        >
          <div className="flex-1">
            <FormField label="Receiver URL" htmlFor="webhook-url" error={form.errors.webhookUrl}>
              <Input
                id="webhook-url"
                type="url"
                inputMode="url"
                placeholder="https://api.example.com/webhooks/nexx"
                value={form.values.webhookUrl}
                disabled={!canEdit}
                onChange={(e) => form.setValue("webhookUrl", e.target.value.trim())}
                className="font-mono text-[13px]"
              />
            </FormField>
          </div>
          {canEdit ? (
            <div className="flex gap-2 sm:pt-6">
              <Button type="submit" disabled={unchanged || update.isPending}>
                Save
              </Button>
              <Button
                type="button"
                variant="outline"
                disabled={!webhookUrl || !unchanged || sendTest.isPending}
                title={webhookUrl ? undefined : "Save a receiver first"}
                onClick={() => sendTest.mutate()}
              >
                <Send /> Send test event
              </Button>
            </div>
          ) : null}
        </form>
      </CardContent>
    </Card>
  );
}
