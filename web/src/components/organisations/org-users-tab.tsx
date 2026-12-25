"use client";

import { useState } from "react";
import { Power, RotateCcw, Search, Settings, Trash2, UserPlus, Users } from "lucide-react";
import { OrgUserDialog } from "@/components/organisations/org-user-dialog";
import { OrgUserSettingsDialog } from "@/components/organisations/org-user-settings-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { InitialsAvatar } from "@/components/shared/initials-avatar";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { TableSkeleton } from "@/components/shared/loading";
import { UserRoles, UserStatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { useDeleteOrgUser, useRestoreOrgUser, useUpdateOrgUser } from "@/hooks/mutations";
import { useOrgRoles, useOrgUserFields, useOrgUsers } from "@/hooks/queries";
import { PageControls } from "@/components/shared/page-controls";
import { formatDate } from "@/lib/constants";
import { fullName, type OrganisationUserResponse } from "@/types/api";

interface OrgUsersTabProps {
  platformSlug: string;
  organisationId: number;
  useEmailAsUsername: boolean;
}

const PAGE_SIZE = 20;

export function OrgUsersTab({ platformSlug, organisationId, useEmailAsUsername }: OrgUsersTabProps) {
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState<"all" | "active" | "deactivated" | "deleted">("all");
  const [page, setPage] = useState(0);
  const users = useOrgUsers(organisationId, { search, status, page, size: PAGE_SIZE });
  const rows = users.data?.content;
  const total = users.data?.page.totalElements;
  const roles = useOrgRoles(organisationId);
  const fields = useOrgUserFields(organisationId);

  const [createOpen, setCreateOpen] = useState(false);
  const [editing, setEditing] = useState<OrganisationUserResponse | null>(null);
  const [deleting, setDeleting] = useState<OrganisationUserResponse | null>(null);
  const [restoring, setRestoring] = useState<OrganisationUserResponse | null>(null);
  const deleteMutation = useDeleteOrgUser(platformSlug, organisationId);
  const restoreMutation = useRestoreOrgUser(platformSlug, organisationId);
  const updateMutation = useUpdateOrgUser(platformSlug, organisationId);

  const loading = users.isLoading;
  const error = users.error;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-muted-foreground">
          {total !== undefined ? `${total} user${total === 1 ? "" : "s"}` : "Users"} of this organisation
        </p>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              aria-label="Search users"
              placeholder="Search name, email, username…"
              className="h-9 w-56 pl-8"
              value={search}
              onChange={(event) => {
                setSearch(event.target.value);
                setPage(0);
              }}
            />
          </div>
          <Select
            value={status}
            onValueChange={(value) => {
              setStatus(value as typeof status);
              setPage(0);
            }}
          >
            <SelectTrigger className="h-9 w-40" aria-label="Filter users by status">
              <SelectValue placeholder="All statuses" />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value="all">All statuses</SelectItem>
              <SelectItem value="active">Active</SelectItem>
              <SelectItem value="deactivated">Deactivated</SelectItem>
              <SelectItem value="deleted">Marked for deletion</SelectItem>
            </SelectContent>
          </Select>
          <Button size="sm" onClick={() => setCreateOpen(true)}>
            <UserPlus /> Add user
          </Button>
        </div>
      </div>

      <Card>
        <CardContent className="p-0">
          {loading ? (
            <div className="p-4">
              <TableSkeleton rows={5} columns={4} />
            </div>
          ) : error ? (
            <div className="p-4">
              <ErrorState error={error} onRetry={() => users.refetch()} />
            </div>
          ) : rows && rows.length > 0 ? (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>User</TableHead>
                  <TableHead>Login</TableHead>
                  <TableHead>Roles</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead className="hidden lg:table-cell">Joined</TableHead>
                  <TableHead className="w-20" />
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((user) => (
                  <TableRow key={user.id}>
                    <TableCell>
                      <div className="flex items-center gap-3">
                        <InitialsAvatar name={fullName(user)} />
                        <div className="min-w-0">
                          <p className="truncate text-sm font-medium">{fullName(user)}</p>
                          <div className="flex flex-col gap-1 text-xs text-muted-foreground mt-0.5">
                            {user.emails && user.emails.length > 0 ? (
                              <div className="flex flex-wrap items-center gap-1.5">
                                {user.emails.map((e) => (
                                  <span key={e.id} className="inline-flex items-center gap-1 rounded bg-muted/60 px-1.5 py-0.5">
                                    <span className={e.isPrimary ? "font-medium text-foreground" : "text-muted-foreground"}>{e.email}</span>
                                    {e.isPrimary && (
                                      <span className="rounded bg-primary/10 px-1 text-[9px] font-semibold text-primary">
                                        primary
                                      </span>
                                    )}
                                    {e.verified ? (
                                      <span
                                        className="rounded-full bg-success/10 px-1.5 py-0.2 text-[10px] font-medium text-success"
                                        title={`Verified${e.verifiedAt ? ` on ${formatDate(e.verifiedAt)}` : ""}`}
                                      >
                                        ✓ verified
                                      </span>
                                    ) : (
                                      <span className="text-[10px] text-muted-foreground/60" title="Unverified">
                                        unverified
                                      </span>
                                    )}
                                  </span>
                                ))}
                              </div>
                            ) : user.email ? (
                              <span className="inline-flex items-center gap-1">
                                {user.email}
                                {user.emailVerified ? (
                                  <span className="inline-flex items-center rounded-full bg-success/10 px-1.5 py-0.2 text-[10px] font-medium text-success" title="Email Verified">
                                    ✓ verified
                                  </span>
                                ) : (
                                  <span className="inline-flex items-center text-[10px] text-muted-foreground/70" title="Email Unverified">
                                    unverified
                                  </span>
                                )}
                              </span>
                            ) : null}

                            {user.phones && user.phones.length > 0 ? (
                              <div className="flex flex-wrap items-center gap-1.5">
                                {user.phones.map((p) => (
                                  <span key={p.id} className="inline-flex items-center gap-1 rounded bg-muted/60 px-1.5 py-0.5">
                                    <span className={p.isPrimary ? "font-medium text-foreground" : "text-muted-foreground"}>{p.phone}</span>
                                    {p.isPrimary && (
                                      <span className="rounded bg-primary/10 px-1 text-[9px] font-semibold text-primary">
                                        primary
                                      </span>
                                    )}
                                    {p.verified ? (
                                      <span
                                        className="rounded-full bg-success/10 px-1.5 py-0.2 text-[10px] font-medium text-success"
                                        title={`Verified${p.verifiedAt ? ` on ${formatDate(p.verifiedAt)}` : ""}`}
                                      >
                                        ✓ verified
                                      </span>
                                    ) : (
                                      <span className="text-[10px] text-muted-foreground/60" title="Unverified">
                                        unverified
                                      </span>
                                    )}
                                  </span>
                                ))}
                              </div>
                            ) : user.phone ? (
                              <span className="inline-flex items-center gap-1">
                                {user.phone}
                                {user.phoneVerified ? (
                                  <span className="inline-flex items-center rounded-full bg-success/10 px-1.5 py-0.2 text-[10px] font-medium text-success" title="Phone Verified">
                                    ✓ verified
                                  </span>
                                ) : (
                                  <span className="inline-flex items-center text-[10px] text-muted-foreground/70" title="Phone Unverified">
                                    unverified
                                  </span>
                                )}
                              </span>
                            ) : null}

                            {!user.email && (!user.emails || user.emails.length === 0) && !user.phone && (!user.phones || user.phones.length === 0) && user.username ? (
                              <span>@{user.username}</span>
                            ) : null}
                          </div>
                          {user.metadata && Object.keys(user.metadata).length > 0 ? (
                            <p className="truncate text-xs text-muted-foreground">
                              {Object.entries(user.metadata)
                                .map(([key, value]) => `${key}: ${value}`)
                                .join(" · ")}
                            </p>
                          ) : null}
                        </div>
                      </div>
                    </TableCell>
                    <TableCell className="text-sm text-muted-foreground">
                      {useEmailAsUsername ? user.email ?? "—" : user.username ?? "—"}
                    </TableCell>
                    <TableCell>
                      <UserRoles roles={user.roles} />
                    </TableCell>
                    <TableCell>
                      <UserStatusBadge enabled={user.enabled} deletedAt={user.deletedAt} />
                    </TableCell>
                    <TableCell className="hidden text-sm text-muted-foreground lg:table-cell">
                      {formatDate(user.createdAt)}
                    </TableCell>
                    <TableCell>
                      <div className="flex items-center justify-end gap-1">
                        {user.deletedAt ? (
                          <Button
                            variant="ghost"
                            size="icon"
                            aria-label={`Restore ${fullName(user)}`}
                            title="Restore account (clears deletion)"
                            disabled={restoreMutation.isPending}
                            onClick={() => setRestoring(user)}
                          >
                            <RotateCcw />
                          </Button>
                        ) : (
                          <>
                            <Button
                              variant="ghost"
                              size="icon"
                              aria-label={`${user.enabled ? "Deactivate" : "Reactivate"} ${fullName(user)}`}
                              title={user.enabled ? "Deactivate (sign-in disabled)" : "Reactivate (allow sign-in)"}
                              disabled={updateMutation.isPending}
                              onClick={() =>
                                updateMutation.mutate({
                                  userId: user.id,
                                  body: { enabled: !user.enabled },
                                })
                              }
                            >
                              <Power />
                            </Button>
                            <Button
                              variant="ghost"
                              size="icon"
                              aria-label={`Settings for ${fullName(user)}`}
                              title="User settings"
                              onClick={() => setEditing(user)}
                            >
                              <Settings />
                            </Button>
                          </>
                        )}
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={`Delete ${fullName(user)}`}
                          title={user.deletedAt ? "Permanently purge scheduled" : "Mark for deletion"}
                          className="text-destructive hover:text-destructive"
                          disabled={!!user.deletedAt}
                          onClick={() => setDeleting(user)}
                        >
                          <Trash2 />
                        </Button>
                      </div>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          ) : (
            <div className="p-4">
              <EmptyState
                icon={Users}
                title="No users in this organisation"
                description="Add users and assign them roles to grant access."
                action={
                  <Button size="sm" onClick={() => setCreateOpen(true)}>
                    <UserPlus /> Add user
                  </Button>
                }
              />
            </div>
          )}
        </CardContent>
      </Card>
      <PageControls page={users.data?.page} onPageChange={setPage} />

      <OrgUserDialog
        platformSlug={platformSlug}
        organisationId={organisationId}
        open={createOpen}
        onOpenChange={setCreateOpen}
        roles={roles.data ?? []}
        fields={fields.data ?? []}
        useEmailAsUsername={useEmailAsUsername}
      />
      {editing ? (
        <OrgUserSettingsDialog
          platformSlug={platformSlug}
          organisationId={organisationId}
          open
          onOpenChange={(open) => {
            if (!open) setEditing(null);
          }}
          roles={roles.data ?? []}
          fields={fields.data ?? []}
          useEmailAsUsername={useEmailAsUsername}
          user={editing}
          onUserChange={setEditing}
        />
      ) : null}

      <ConfirmDialog
        open={!!deleting}
        onOpenChange={(open) => !open && setDeleting(null)}
        title="Delete organisation user"
        description={
          deleting
            ? `${fullName(deleting)} will be signed out and marked for deletion. Data is permanently removed after 30 days unless you restore the account before then.`
            : ""
        }
        confirmLabel="Mark for deletion"
        pending={deleteMutation.isPending}
        onConfirm={async () => {
          if (deleting) {
            await deleteMutation.mutateAsync(deleting.id);
            setDeleting(null);
          }
        }}
      />

      <ConfirmDialog
        open={!!restoring}
        onOpenChange={(open) => !open && setRestoring(null)}
        title="Restore this account?"
        description={
          restoring
            ? `${fullName(restoring)} will be able to sign in again and will no longer be purged. Old sessions stay revoked; the user must sign in afresh.`
            : ""
        }
        confirmLabel="Restore account"
        pending={restoreMutation.isPending}
        onConfirm={async () => {
          if (restoring) {
            await restoreMutation.mutateAsync(restoring.id);
            setRestoring(null);
          }
        }}
      />
    </div>
  );
}
