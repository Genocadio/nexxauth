"use client";

import { useState } from "react";
import { AppWindow, Plus } from "lucide-react";
import { ClientTokenDialog } from "@/components/organisations/client-token-dialog";
import { OrgClientDialog } from "@/components/organisations/org-client-dialog";
import { OrgClientEffectiveDialog } from "@/components/organisations/org-client-effective-dialog";
import { OrgClientRow } from "@/components/organisations/org-client-row";
import { OrgClientLinksDialog } from "@/components/organisations/org-client-links-dialog";
import { OrgClientSettingsDialog } from "@/components/organisations/org-client-settings-dialog";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { TableSkeleton } from "@/components/shared/loading";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  Table,
  TableBody,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { useDeleteOrgClient, useRotateOrgClientToken } from "@/hooks/mutations";
import { useOrgClients } from "@/hooks/queries";
import type { OrganisationClientResponse } from "@/types/api";

interface OrgClientsTabProps {
  platformSlug: string;
  organisationId: number;
}



export function OrgClientsTab({ platformSlug, organisationId }: OrgClientsTabProps) {
  const clients = useOrgClients(organisationId);
  const deleteMutation = useDeleteOrgClient(platformSlug, organisationId);
  const rotateMutation = useRotateOrgClientToken(platformSlug, organisationId);

  const [createOpen, setCreateOpen] = useState(false);
  const [editing, setEditing] = useState<OrganisationClientResponse | null>(null);
  const [settingsClient, setSettingsClient] = useState<OrganisationClientResponse | null>(null);
  const [linksClient, setLinksClient] = useState<OrganisationClientResponse | null>(null);
  const [deleting, setDeleting] = useState<OrganisationClientResponse | null>(null);
  const [rotating, setRotating] = useState<OrganisationClientResponse | null>(null);
  const [effectiveClient, setEffectiveClient] = useState<OrganisationClientResponse | null>(null);
  const [token, setToken] = useState<string | null>(null);

  return (
    <div className="space-y-4">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h2 className="text-base font-medium">
            Clients{clients.data ? ` (${clients.data.length})` : ""}
          </h2>
          <p className="text-sm text-muted-foreground">
            The apps and servers that call this organisation&apos;s APIs. A client isn&apos;t tied to one service:
            choose under &ldquo;Services&rdquo; on each client whether it may use NexxAuth, NexxNotify or NexxPay.
          </p>
        </div>
        <Button size="sm" onClick={() => setCreateOpen(true)}>
          <Plus /> New client
        </Button>
      </div>

      <Card>
        <CardContent className="p-0">
          {clients.isLoading ? (
            <div className="p-4">
              <TableSkeleton rows={4} columns={5} />
            </div>
          ) : clients.isError ? (
            <div className="p-4">
              <ErrorState error={clients.error} onRetry={() => clients.refetch()} />
            </div>
          ) : clients.data && clients.data.length > 0 ? (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Client</TableHead>
                  <TableHead>Type</TableHead>
                  <TableHead>Auth</TableHead>
                  <TableHead className="hidden md:table-cell">Services</TableHead>
                  <TableHead className="hidden lg:table-cell">Origins</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead className="hidden md:table-cell">Created</TableHead>
                  <TableHead className="w-40" />
                </TableRow>
              </TableHeader>
              <TableBody>
                {clients.data.map((client) => (
                  <OrgClientRow
                    key={client.clientKey}
                    client={client}
                    actions={{
                      onEdit: () => setEditing(client),
                      onLinks: () => setLinksClient(client),
                      onEffective: () => setEffectiveClient(client),
                      onSettings: () => setSettingsClient(client),
                      onRotate: () => setRotating(client),
                      onDelete: () => setDeleting(client),
                    }}
                  />
                ))}
              </TableBody>
            </Table>
          ) : (
            <div className="p-4">
              <EmptyState
                icon={AppWindow}
                title="No clients yet"
                description="Clients are the external apps that talk to this organisation's API. Create one to mint a static token and a browser allow-list."
                action={
                  <Button size="sm" onClick={() => setCreateOpen(true)}>
                    <Plus /> New client
                  </Button>
                }
              />
            </div>
          )}
        </CardContent>
      </Card>

      {/* Create dialog */}
      <OrgClientDialog
        key="create"
        platformSlug={platformSlug}
        organisationId={organisationId}
        open={createOpen}
        onOpenChange={setCreateOpen}
        onCreated={(created) => {
          if (created.token) setToken(created.token);
        }}
      />

      {/* Edit dialog */}
      <OrgClientDialog
        key={editing?.clientKey ?? "edit"}
        platformSlug={platformSlug}
        organisationId={organisationId}
        open={!!editing}
        onOpenChange={(open) => !open && setEditing(null)}
        client={editing ?? undefined}
      />

      {/* Links dialog */}
      {linksClient ? (
        <OrgClientLinksDialog
          key={linksClient.clientKey}
          platformSlug={platformSlug}
          organisationId={organisationId}
          clientKey={linksClient.clientKey}
          clientName={linksClient.name}
          open={!!linksClient}
          onOpenChange={(open) => !open && setLinksClient(null)}
        />
      ) : null}

      {/* Settings dialog */}
      {settingsClient ? (
        <OrgClientSettingsDialog
          key={settingsClient.clientKey}
          platformSlug={platformSlug}
          organisationId={organisationId}
          open={!!settingsClient}
          onOpenChange={(open) => !open && setSettingsClient(null)}
          client={settingsClient}
        />
      ) : null}

      <OrgClientEffectiveDialog
        organisationId={organisationId}
        client={effectiveClient}
        onClose={() => setEffectiveClient(null)}
      />

      {/* Delete confirm */}
      <ConfirmDialog
        open={!!deleting}
        onOpenChange={(open) => !open && setDeleting(null)}
        title="Delete client?"
        description={`"${deleting?.name}" will stop being recognised immediately. Its token — if any — is revoked.`}
        confirmLabel="Delete client"
        pending={deleteMutation.isPending}
        onConfirm={async () => {
          if (deleting) await deleteMutation.mutateAsync(deleting.clientKey);
          setDeleting(null);
        }}
      />

      {/* Rotate token confirm */}
      <ConfirmDialog
        open={!!rotating}
        onOpenChange={(open) => !open && setRotating(null)}
        title="Rotate token?"
        description={`A new token replaces "${rotating?.name}"'s current one. The old token stops working immediately, and the new one is shown once.`}
        confirmLabel="Rotate token"
        pending={rotateMutation.isPending}
        onConfirm={async () => {
          if (rotating) {
            const result = await rotateMutation.mutateAsync(rotating.clientKey);
            if (result.token) setToken(result.token);
          }
          setRotating(null);
        }}
      />

      {/* Token display */}
      <ClientTokenDialog
        open={!!token}
        onOpenChange={(open) => !open && setToken(null)}
        token={token ?? ""}
        title="Client token"
      />
    </div>
  );
}
