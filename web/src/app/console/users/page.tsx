"use client";

import { useState } from "react";
import { LogOut, Mail, RefreshCw, Trash2, UserPlus, X } from "lucide-react";
import { InvitationLink, InviteMemberDialog } from "@/components/users/invite-member-dialog";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { InitialsAvatar } from "@/components/shared/initials-avatar";
import { PageHeader } from "@/components/shared/page-header";
import { TableSkeleton } from "@/components/shared/loading";
import { RoleBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useLeavePlatform } from "@/hooks/use-auth";
import {
  useChangeMemberRole,
  useRemoveMember,
  useResendInvitation,
  useRevokeInvitation,
} from "@/hooks/mutations";
import { usePlatformInvitations, usePlatformMembers, usePlatformRole, usePlatformSlug } from "@/hooks/queries";
import { formatDate } from "@/lib/constants";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import { fullName, type PlatformMemberResponse, type SentInvitationResponse } from "@/types/api";
import { ROLE_META, type Role } from "@/types/enums";

const ROLE_OPTIONS: Role[] = ["SUPER_USER", "READ_ONLY"];

/** The platform's members and, for super users, its pending invitations. */
export default function PlatformMembersPage() {
  const platformSlug = usePlatformSlug() ?? "";
  const isSuperUser = usePlatformRole() === "SUPER_USER";
  const [inviteOpen, setInviteOpen] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const leave = useLeavePlatform(platformSlug);

  return (
    <div className="space-y-6">
      <PageHeader
        title="Members"
        description="People with access to this platform and their role. New members join by invitation."
        actions={
          <div className="flex gap-2">
            <Button variant="outline" onClick={() => setLeaving(true)}>
              <LogOut /> Leave
            </Button>
            {isSuperUser ? (
              <Button onClick={() => setInviteOpen(true)}>
                <UserPlus /> Invite member
              </Button>
            ) : null}
          </div>
        }
      />
      <MembersCard platformSlug={platformSlug} manage={isSuperUser} />
      {isSuperUser ? <InvitationsCard platformSlug={platformSlug} onInvite={() => setInviteOpen(true)} /> : null}

      <InviteMemberDialog platformSlug={platformSlug} open={inviteOpen} onOpenChange={setInviteOpen} />
      <ConfirmDialog
        open={leaving}
        onOpenChange={setLeaving}
        title="Leave this platform?"
        description="You lose access straight away. To come back, a super user has to invite you again."
        confirmLabel="Leave platform"
        pending={leave.isPending}
        onConfirm={() => leave.mutateAsync().then(() => setLeaving(false))}
      />
    </div>
  );
}

function MembersCard({ platformSlug, manage }: { platformSlug: string; manage: boolean }) {
  const members = usePlatformMembers();
  const myId = useAppSelector(selectPlatformSession)?.user.id;
  const changeRole = useChangeMemberRole(platformSlug);
  const remove = useRemoveMember(platformSlug);
  const [removing, setRemoving] = useState<PlatformMemberResponse | null>(null);

  if (members.isLoading) return <TableSkeleton rows={4} columns={4} />;
  if (members.isError) return <ErrorState error={members.error} onRetry={() => members.refetch()} />;

  return (
    <Card>
      <CardContent className="p-0">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Member</TableHead>
              <TableHead>Role</TableHead>
              <TableHead className="hidden lg:table-cell">Joined</TableHead>
              <TableHead className="w-12" />
            </TableRow>
          </TableHeader>
          <TableBody>
            {(members.data ?? []).map((member) => (
              <TableRow key={member.id}>
                <TableCell>
                  <div className="flex items-center gap-3">
                    <InitialsAvatar name={fullName(member)} />
                    <div className="min-w-0">
                      <p className="truncate text-sm font-medium">
                        {fullName(member)} {member.id === myId ? <span className="text-muted-foreground">(you)</span> : null}
                      </p>
                      <p className="truncate text-xs text-muted-foreground">{member.email}</p>
                    </div>
                  </div>
                </TableCell>
                <TableCell>
                  {manage ? (
                    <Select
                      value={member.role}
                      onValueChange={(role) => changeRole.mutate({ accountId: member.id, role: role as Role })}
                    >
                      <SelectTrigger className="w-36" aria-label={`Role of ${fullName(member)}`}>
                        <SelectValue />
                      </SelectTrigger>
                      <SelectContent>
                        {ROLE_OPTIONS.map((role) => (
                          <SelectItem key={role} value={role}>
                            {ROLE_META[role].label}
                          </SelectItem>
                        ))}
                      </SelectContent>
                    </Select>
                  ) : (
                    <RoleBadge role={member.role} />
                  )}
                </TableCell>
                <TableCell className="hidden text-sm text-muted-foreground lg:table-cell">
                  {formatDate(member.joinedAt)}
                </TableCell>
                <TableCell>
                  {manage && member.id !== myId ? (
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={`Remove ${fullName(member)}`}
                      onClick={() => setRemoving(member)}
                    >
                      <Trash2 />
                    </Button>
                  ) : null}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </CardContent>
      <ConfirmDialog
        open={!!removing}
        onOpenChange={(open) => !open && setRemoving(null)}
        title={`Remove ${removing ? fullName(removing) : "member"}?`}
        description="They lose access to this platform straight away. Their account and other platforms are not affected."
        confirmLabel="Remove"
        pending={remove.isPending}
        onConfirm={async () => {
          if (!removing) return;
          await remove.mutateAsync(removing.id);
          setRemoving(null);
        }}
      />
    </Card>
  );
}

function InvitationsCard({ platformSlug, onInvite }: { platformSlug: string; onInvite: () => void }) {
  const invitations = usePlatformInvitations(true);
  const resend = useResendInvitation(platformSlug);
  const revoke = useRevokeInvitation(platformSlug);
  const [resent, setResent] = useState<SentInvitationResponse | null>(null);
  // Fixed when the card mounts: enough to label links that have already expired.
  const [now] = useState(() => Date.now());

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Pending invitations</CardTitle>
      </CardHeader>
      <CardContent className="p-0">
        {invitations.isLoading ? (
          <div className="p-4"><TableSkeleton rows={2} columns={3} /></div>
        ) : invitations.isError ? (
          <div className="p-4"><ErrorState error={invitations.error} onRetry={() => invitations.refetch()} /></div>
        ) : invitations.data && invitations.data.length > 0 ? (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Email</TableHead>
                <TableHead>Role</TableHead>
                <TableHead className="hidden md:table-cell">Expires</TableHead>
                <TableHead className="w-24" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {invitations.data.map((invitation) => {
                const expired = new Date(invitation.expiresAt).getTime() <= now;
                return (
                  <TableRow key={invitation.id}>
                    <TableCell className="text-sm">{invitation.email}</TableCell>
                    <TableCell><RoleBadge role={invitation.role} /></TableCell>
                    <TableCell className="hidden text-sm text-muted-foreground md:table-cell">
                      {expired ? "Expired" : formatDate(invitation.expiresAt)}
                    </TableCell>
                    <TableCell>
                      <div className="flex justify-end gap-1">
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={`New link for ${invitation.email}`}
                          disabled={resend.isPending}
                          onClick={() => resend.mutateAsync(invitation.id).then(setResent)}
                        >
                          <RefreshCw />
                        </Button>
                        <Button
                          variant="ghost"
                          size="icon"
                          aria-label={`Revoke invitation for ${invitation.email}`}
                          disabled={revoke.isPending}
                          onClick={() => revoke.mutate(invitation.id)}
                        >
                          <X />
                        </Button>
                      </div>
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        ) : (
          <div className="p-4">
            <EmptyState
              icon={Mail}
              title="No pending invitations"
              description="Invite someone by email; they join with the link you share."
              action={<Button variant="outline" onClick={onInvite}><UserPlus /> Invite member</Button>}
            />
          </div>
        )}
      </CardContent>
      <Dialog open={!!resent} onOpenChange={(open) => !open && setResent(null)}>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle>New invitation link</DialogTitle>
          </DialogHeader>
          {resent ? <InvitationLink sent={resent} /> : null}
          <DialogFooter>
            <Button onClick={() => setResent(null)}>Done</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </Card>
  );
}
