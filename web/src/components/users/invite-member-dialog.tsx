"use client";

import { useState } from "react";
import { Loader2 } from "lucide-react";
import { CopyButton } from "@/components/shared/copy-button";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { useInviteMember } from "@/hooks/mutations";
import { useForm } from "@/hooks/use-form";
import { inviteMemberSchema } from "@/lib/validation";
import type { SentInvitationResponse } from "@/types/api";
import { ROLE_META, type Role } from "@/types/enums";

const ROLE_OPTIONS: Role[] = ["READ_ONLY", "SUPER_USER"];

/** The one-time link of a sent invitation, to copy and share with the invitee. */
export function InvitationLink({ sent }: { sent: SentInvitationResponse }) {
  const url = `${window.location.origin}/invite/${sent.token}`;
  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2 rounded-lg border bg-muted/40 p-2">
        <code className="min-w-0 flex-1 truncate text-xs">{url}</code>
        <CopyButton value={url} label="Copy invitation link" />
      </div>
      <p className="text-xs text-muted-foreground">
        Send this link to {sent.invitation.email} — it is shown only now. It works once, for that email
        only, and expires in 7 days. Lost it? Re-send the invitation for a new link.
      </p>
    </div>
  );
}

interface InviteMemberDialogProps {
  platformSlug: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/** Invites an email with a role, then shows the invitation link to share. */
export function InviteMemberDialog({ platformSlug, open, onOpenChange }: InviteMemberDialogProps) {
  const invite = useInviteMember(platformSlug);
  const [sent, setSent] = useState<SentInvitationResponse | null>(null);
  const form = useForm(inviteMemberSchema, { email: "", role: "READ_ONLY" });

  // Closing clears the form and the shown link, so the next invite starts blank.
  const close = () => {
    setSent(null);
    form.reset();
    onOpenChange(false);
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !invite.isPending && (next ? onOpenChange(true) : close())}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{sent ? "Invitation ready" : "Invite a member"}</DialogTitle>
          <DialogDescription>
            {sent
              ? "Share the link with the person you invited."
              : "They join by opening the link, signed in with this email (or signing up with it)."}
          </DialogDescription>
        </DialogHeader>
        {sent ? (
          <InvitationLink sent={sent} />
        ) : (
          <form
            id="invite-member-form"
            onSubmit={form.handleSubmit(async (data) => setSent(await invite.mutateAsync(data)))}
            className="space-y-4"
          >
            <FormField label="Email" htmlFor="invite-email" error={form.errors.email}>
              <Input
                id="invite-email"
                type="email"
                value={form.values.email}
                onChange={(e) => form.setValue("email", e.target.value)}
              />
            </FormField>
            <FormField label="Role" error={form.errors.role}>
              <Select value={form.values.role} onValueChange={(value) => form.setValue("role", value as Role)}>
                <SelectTrigger className="w-full">
                  <SelectValue placeholder="Select a role" />
                </SelectTrigger>
                <SelectContent>
                  {ROLE_OPTIONS.map((role) => (
                    <SelectItem key={role} value={role}>
                      {ROLE_META[role].label}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </FormField>
            {form.submitError ? (
              <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
            ) : null}
          </form>
        )}
        <DialogFooter>
          {sent ? (
            <Button onClick={close}>Done</Button>
          ) : (
            <Button type="submit" form="invite-member-form" disabled={invite.isPending} className="gap-2">
              {invite.isPending ? <Loader2 className="animate-spin" /> : null}
              Create invitation
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
