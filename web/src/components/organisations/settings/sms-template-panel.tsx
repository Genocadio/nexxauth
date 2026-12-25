"use client";

import { Eye } from "lucide-react";
import { FormField } from "@/components/shared/form-field";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";

const SMS_PART = 160;

interface SmsTemplatePanelProps {
  editing: boolean;
  body: string;
  onBodyChange: (body: string) => void;
  defaultBody: string;
  /** The message as a user would receive it, placeholders filled in. */
  preview: string;
}

/** The SMS template: an editor beside a phone preview while editing, the preview alone otherwise. */
export function SmsTemplatePanel({ editing, body, onBodyChange, defaultBody, preview }: SmsTemplatePanelProps) {
  if (!editing) {
    return (
      <div className="space-y-4">
        <div className="flex flex-col md:flex-row gap-6 items-center justify-center p-6 border rounded-lg bg-muted/10">
          <PhonePreview message={preview} className="w-full max-w-[300px]" />
          <div className="space-y-2 max-w-sm text-sm">
            <p className="font-medium text-foreground">SMS Notification Preview</p>
            <p className="text-xs text-muted-foreground">
              This is the actual SMS copy delivered when sending one-time verification codes or password reset notices to mobile numbers.
            </p>
            <div className="pt-2 text-xs text-muted-foreground">
              <span>Length: {body.length || defaultBody.length} characters</span>
            </div>
          </div>
        </div>
      </div>
    );
  }
  const parts = Math.max(1, Math.ceil((body.length || 1) / SMS_PART));
  return (
    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
      <div className="space-y-4">
        <FormField
          label="SMS Message Body"
          htmlFor="sms-body"
          hint="Keep concise (160 characters per standard SMS part)"
        >
          <Textarea
            id="sms-body"
            rows={4}
            value={body}
            onChange={(e) => onBodyChange(e.target.value)}
            placeholder={defaultBody}
          />
        </FormField>
        <div className="flex items-center justify-between text-xs text-muted-foreground">
          <span>
            Length: {body.length} characters ({parts} SMS segment{parts > 1 ? "s" : ""})
          </span>
        </div>
      </div>
      <div className="space-y-2">
        <Label className="text-xs font-medium text-muted-foreground flex items-center gap-1.5">
          <Eye className="h-3.5 w-3.5" /> Mobile SMS Preview
        </Label>
        <PhonePreview message={preview} className="mx-auto max-w-[280px]" />
      </div>
    </div>
  );
}

/** A message bubble on a phone-shaped frame. */
function PhonePreview({ message, className }: { message: string; className: string }) {
  return (
    <div className={`${className} rounded-2xl border-2 border-muted bg-muted/20 p-3 shadow-sm`}>
      <div className="mx-auto mb-3 h-1 w-12 rounded-full bg-muted-foreground/30" />
      <div className="rounded-xl bg-background p-3 min-h-[160px] flex flex-col justify-end">
        <div className="self-end rounded-2xl rounded-br-xs bg-primary px-3 py-2 text-xs text-primary-foreground shadow-xs max-w-[90%]">
          <p className="whitespace-pre-wrap">{message}</p>
          <span className="mt-1 block text-[10px] text-primary-foreground/70 text-right">Just now</span>
        </div>
      </div>
    </div>
  );
}
