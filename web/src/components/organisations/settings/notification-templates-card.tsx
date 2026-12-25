"use client";

import { useMemo, useState } from "react";
import {
  Bell,
  Check,
  Copy,
  Eye,
  Loader2,
  Mail,
  Pencil,
  RefreshCw,
  Smartphone,
  X,
} from "lucide-react";
import { ErrorState } from "@/components/shared/error-state";
import { FormField } from "@/components/shared/form-field";
import { TableSkeleton } from "@/components/shared/loading";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { Textarea } from "@/components/ui/textarea";
import { useUpdateOrgNotificationTemplates } from "@/hooks/mutations";
import { useOrganisation, useOrgNotificationTemplates } from "@/hooks/queries";
import { toast } from "sonner";
import type { OrgSettingsTabProps } from "./types";
import { defaultTemplatesFor, withSampleValues } from "./notification-template-defaults";
import { SmsTemplatePanel } from "./sms-template-panel";

// ---------------------------------------------------------------------------
// Notification Settings & Live Preview Template Editor
// ---------------------------------------------------------------------------

export function NotificationTemplatesCard({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const org = useOrganisation(organisationId);
  const templates = useOrgNotificationTemplates(organisationId);
  const update = useUpdateOrgNotificationTemplates(platformSlug, organisationId);

  const orgName = org.data?.name || "Organisation";

  const [isEditing, setIsEditing] = useState(false);
  const [emailSubject, setEmailSubject] = useState("");
  const [emailBody, setEmailBody] = useState("");
  const [emailHtml, setEmailHtml] = useState("");
  const [smsBody, setSmsBody] = useState("");
  const [copiedTag, setCopiedTag] = useState<string | null>(null);
  const [channelTab, setChannelTab] = useState("email");

  const hydrate = (data: typeof templates.data) => {
    setEmailSubject(data?.email.subject || "");
    setEmailBody(data?.email.body || "");
    setEmailHtml(data?.email.html || "");
    setSmsBody(data?.sms.body || "");
  };

  /* Hydrate state from fetched templates. Adjusting state during render (React's
     "derive state from props" pattern) rather than in an effect: the effect
     version rendered once with empty inputs, then again with server values,
     which react-hooks/set-state-in-effect flags as a cascading render. */
  const [hydratedFrom, setHydratedFrom] = useState(templates.data);
  if (templates.data !== hydratedFrom) {
    setHydratedFrom(templates.data);
    hydrate(templates.data);
  }

  const defaultTemplates = useMemo(() => defaultTemplatesFor(orgName), [orgName]);

  const handleResetToDefault = () => {
    setEmailSubject(defaultTemplates.subject);
    setEmailBody(defaultTemplates.body);
    setEmailHtml(defaultTemplates.html);
    setSmsBody(defaultTemplates.sms);
    toast.info("Reset to default template. Click 'Save changes' to apply.");
  };

  const handleCancel = () => {
    hydrate(templates.data);
    setIsEditing(false);
  };

  const copyTag = (tag: string) => {
    navigator.clipboard.writeText(tag);
    setCopiedTag(tag);
    toast.success(`Copied ${tag} to clipboard`);
    setTimeout(() => setCopiedTag(null), 2000);
  };

  const handleSave = async () => {
    try {
      await update.mutateAsync({
        emailSubject: emailSubject.trim() || undefined,
        emailBody: emailBody.trim() || undefined,
        emailHtml: emailHtml.trim() || undefined,
        smsBody: smsBody.trim() || undefined,
      });
      setIsEditing(false);
    } catch {
      // update mutation handles toast
    }
  };

  const previewSubject = withSampleValues(emailSubject || defaultTemplates.subject, orgName);
  const previewHtml = withSampleValues(emailHtml || defaultTemplates.html, orgName);
  const previewSms = withSampleValues(smsBody || defaultTemplates.sms, orgName);

  if (templates.isLoading) return <TableSkeleton rows={4} columns={2} />;
  if (templates.isError)
    return <ErrorState error={templates.error} onRetry={() => templates.refetch()} />;

  const flowId = templates.data?.flowId || `org_${organisationId}_auth`;

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <CardTitle className="flex items-center gap-2 text-base">
              <Bell className="h-4 w-4 text-primary" />
              {isEditing ? "Edit Notification Templates" : "Notification Settings & Templates"}
            </CardTitle>
            <CardDescription>
              {isEditing
                ? "Customize email and SMS templates. You can use dynamic placeholder variables."
                : "Preview email & SMS verification notices sent to your organisation's users."}
            </CardDescription>
          </div>
          <div className="flex items-center gap-2">
            <Badge variant="outline" className="font-mono text-xs">
              Flow: {flowId}
            </Badge>
            {isEditing ? (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={handleResetToDefault}
                className="gap-1 text-xs"
              >
                <RefreshCw className="h-3 w-3" /> Reset default
              </Button>
            ) : (
              <Button
                type="button"
                size="sm"
                onClick={() => setIsEditing(true)}
                className="gap-1.5 text-xs"
              >
                <Pencil className="h-3.5 w-3.5" /> Edit Template
              </Button>
            )}
          </div>
        </div>
      </CardHeader>
      <CardContent className="space-y-6">
        {/* Placeholder tags toolbar (shown in edit mode) */}
        {isEditing && (
          <div className="rounded-lg border bg-muted/40 p-3 space-y-2">
            <p className="text-xs font-medium text-foreground">Available Placeholder Variables (Click to copy):</p>
            <div className="flex flex-wrap gap-2">
              {["{{code}}", "{{link}}", "{{organisationName}}"].map((tag) => (
                <Badge
                  key={tag}
                  variant="secondary"
                  onClick={() => copyTag(tag)}
                  className="cursor-pointer font-mono text-xs transition-colors hover:bg-primary/20 hover:text-primary gap-1"
                >
                  {copiedTag === tag ? <Check className="h-3 w-3 text-success" /> : <Copy className="h-3 w-3" />}
                  {tag}
                </Badge>
              ))}
            </div>
          </div>
        )}

        {/* Channel tabs: Email vs SMS */}
        <Tabs value={channelTab} onValueChange={setChannelTab}>
          <TabsList className="grid w-full grid-cols-2 max-w-sm">
            <TabsTrigger value="email" className="gap-2">
              <Mail className="h-4 w-4" /> Email Template
            </TabsTrigger>
            <TabsTrigger value="sms" className="gap-2">
              <Smartphone className="h-4 w-4" /> SMS Template
            </TabsTrigger>
          </TabsList>

          {/* Email Tab */}
          <TabsContent value="email" className="mt-4 space-y-6">
            {isEditing ? (
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                {/* Form Editor */}
                <div className="space-y-4">
                  <FormField
                    label="Email Subject"
                    htmlFor="email-subject"
                    hint="Supports {{code}} and {{organisationName}}"
                  >
                    <Input
                      id="email-subject"
                      value={emailSubject}
                      onChange={(e) => setEmailSubject(e.target.value)}
                      placeholder={defaultTemplates.subject}
                    />
                  </FormField>

                  <FormField
                    label="Email HTML Body"
                    htmlFor="email-html"
                    hint="Custom HTML template with embedded styling"
                  >
                    <Textarea
                      id="email-html"
                      rows={8}
                      value={emailHtml}
                      onChange={(e) => setEmailHtml(e.target.value)}
                      placeholder={defaultTemplates.html}
                      className="font-mono text-xs"
                    />
                  </FormField>

                  <FormField
                    label="Email Plain-Text Fallback"
                    htmlFor="email-body"
                    hint="Displayed by non-HTML mail clients"
                  >
                    <Textarea
                      id="email-body"
                      rows={3}
                      value={emailBody}
                      onChange={(e) => setEmailBody(e.target.value)}
                      placeholder={defaultTemplates.body}
                    />
                  </FormField>
                </div>

                {/* Live Email Preview */}
                <div className="space-y-2">
                  <Label className="text-xs font-medium text-muted-foreground flex items-center gap-1.5">
                    <Eye className="h-3.5 w-3.5" /> Live Email Preview
                  </Label>
                  <div className="rounded-lg border bg-background shadow-xs overflow-hidden">
                    {/* Mock Email Client Header */}
                    <div className="border-b bg-muted/30 p-3 space-y-1.5 text-xs">
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-muted-foreground">From:</span>
                        <span className="text-foreground">{orgName} &lt;noreply@med.rw&gt;</span>
                      </div>
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-muted-foreground">Subject:</span>
                        <span className="font-medium text-foreground">{previewSubject}</span>
                      </div>
                    </div>
                    {/* Mock Email Body */}
                    <div className="p-4 min-h-[220px] bg-slate-50/50 dark:bg-slate-950/50">
                      <div
                        className="text-sm max-w-full overflow-auto"
                        dangerouslySetInnerHTML={{ __html: previewHtml }}
                      />
                    </div>
                  </div>
                </div>
              </div>
            ) : (
              /* View Mode Preview */
              <div className="space-y-4">
                <div className="rounded-lg border bg-background shadow-xs overflow-hidden">
                  <div className="border-b bg-muted/30 p-3.5 space-y-1.5 text-sm">
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-muted-foreground w-16 text-xs">From:</span>
                      <span className="text-foreground text-xs">{orgName} &lt;noreply@med.rw&gt;</span>
                    </div>
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-muted-foreground w-16 text-xs">Subject:</span>
                      <span className="font-semibold text-foreground text-xs">{previewSubject}</span>
                    </div>
                  </div>
                  <div className="p-6 bg-slate-50/50 dark:bg-slate-950/50 min-h-[240px]">
                    <div
                      className="text-sm max-w-full overflow-auto"
                      dangerouslySetInnerHTML={{ __html: previewHtml }}
                    />
                  </div>
                </div>

                {emailBody && (
                  <div className="rounded-lg border p-3 bg-muted/20">
                    <Label className="text-xs font-medium text-muted-foreground">Plain-Text Fallback:</Label>
                    <p className="mt-1 text-xs text-foreground font-mono whitespace-pre-wrap">{emailBody}</p>
                  </div>
                )}
              </div>
            )}
          </TabsContent>

          {/* SMS Tab */}
          <TabsContent value="sms" className="mt-4 space-y-6">
            <SmsTemplatePanel
              editing={isEditing}
              body={smsBody}
              onBodyChange={setSmsBody}
              defaultBody={defaultTemplates.sms}
              preview={previewSms}
            />
          </TabsContent>
        </Tabs>

        {/* Action Buttons (Edit mode) */}
        {isEditing && (
          <div className="flex items-center justify-end gap-3 pt-4 border-t">
            <Button
              type="button"
              variant="outline"
              disabled={update.isPending}
              onClick={handleCancel}
              className="gap-1.5"
            >
              <X className="h-3.5 w-3.5" /> Cancel
            </Button>
            <Button
              type="button"
              disabled={update.isPending}
              onClick={handleSave}
              className="gap-2"
            >
              {update.isPending ? <Loader2 className="animate-spin" /> : <Check className="h-3.5 w-3.5" />}
              Save changes
            </Button>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
