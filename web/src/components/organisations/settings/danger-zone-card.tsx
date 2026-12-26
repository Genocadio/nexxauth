"use client";

import { useState } from "react";
import { Loader2, Trash2 } from "lucide-react";
import { useRouter } from "next/navigation";
import { ErrorState } from "@/components/shared/error-state";
import { FormField } from "@/components/shared/form-field";
import { TableSkeleton } from "@/components/shared/loading";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { useDeleteOrganisation } from "@/hooks/mutations";
import { useOrganisation } from "@/hooks/queries";
import type { OrgSettingsTabProps } from "./types";

// ---------------------------------------------------------------------------
// Settings › General: Danger Zone
// ---------------------------------------------------------------------------

export function DangerZoneCard({ platformSlug, organisationId }: OrgSettingsTabProps) {
  const org = useOrganisation(organisationId);
  const router = useRouter();
  const remove = useDeleteOrganisation(platformSlug, organisationId);

  const [open, setOpen] = useState(false);
  const [typedName, setTypedName] = useState("");

  if (org.isLoading) return <TableSkeleton rows={2} columns={2} />;
  if (org.isError || !org.data)
    return <ErrorState error={org.error ?? new Error("Organisation not found")} onRetry={() => org.refetch()} />;

  const data = org.data;

  return (
    <>
      <Card className="border-destructive/40">
        <CardHeader>
          <CardTitle className="text-base text-destructive">Danger zone</CardTitle>
          <CardDescription>
            Deleting an organisation removes its users, roles, signing keys and sessions permanently.
          </CardDescription>
        </CardHeader>
        <CardContent>
          <Button
            variant="destructive"
            className="gap-2"
            onClick={() => {
              setTypedName("");
              setOpen(true);
            }}
          >
            <Trash2 /> Delete organisation
          </Button>
        </CardContent>
      </Card>

      <Dialog open={open} onOpenChange={(next) => !remove.isPending && setOpen(next)}>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle>Delete this organisation?</DialogTitle>
            <DialogDescription>
              This permanently removes the organisation and all of its users, roles,
              signing keys and sessions. It cannot be undone.
            </DialogDescription>
          </DialogHeader>
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (typedName.trim() !== data.name || remove.isPending) return;
              void (async () => {
                await remove.mutateAsync();
                setOpen(false);
                router.replace("/console/organisations");
              })();
            }}
            className="space-y-4"
          >
            <div className="rounded-md border border-destructive/40 bg-destructive/5 px-3 py-2 font-mono text-sm">
              {data.name}
            </div>
            <FormField label="Type the organisation name to confirm" htmlFor="delete-confirm">
              <Input
                id="delete-confirm"
                value={typedName}
                onChange={(e) => setTypedName(e.target.value)}
                autoFocus
                autoComplete="off"
                aria-invalid={typedName.trim() !== "" && typedName.trim() !== data.name}
              />
            </FormField>
            <DialogFooter>
              <Button
                type="button"
                variant="outline"
                onClick={() => setOpen(false)}
                disabled={remove.isPending}
              >
                Cancel
              </Button>
              <Button
                type="submit"
                variant="destructive"
                className="gap-2"
                disabled={remove.isPending || typedName.trim() !== data.name}
              >
                {remove.isPending ? <Loader2 className="animate-spin" /> : <Trash2 />}
                Delete organisation
              </Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>
    </>
  );
}
