"use client";

import { Gauge, Link, Pencil, RefreshCw, Settings, Trash2 } from "lucide-react";
import { CopyButton } from "@/components/shared/copy-button";
import { EnabledBadge, ToneBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { TableCell, TableRow } from "@/components/ui/table";
import { formatDate } from "@/lib/constants";
import type { OrganisationClientResponse } from "@/types/api";
import { CLIENT_SERVICE_META, CLIENT_TYPE_META, CLIENT_TYPE_TONE, type BadgeTone } from "@/types/enums";

export interface OrgClientRowActions {
  onEdit: () => void;
  onLinks: () => void;
  onEffective: () => void;
  onSettings: () => void;
  onRotate: () => void;
  onDelete: () => void;
}

function authLabel(client: OrganisationClientResponse): { label: string; tone: BadgeTone } {
  return client.requireAuthentication
    ? { label: "Token auth", tone: "success" }
    : { label: "Sign-in only", tone: "secondary" };
}

function restrictionBadges(client: OrganisationClientResponse): string[] {
  const badges: string[] = [];
  if (!client.allowLogin) badges.push("No login");
  if (!client.allowRegister) badges.push("No register");
  if (client.allowedRoles.length > 0 && client.roleRestrictionMode !== "NONE") {
    const mode = client.roleRestrictionMode === "BLOCKLIST" ? "blocked" : "allowed";
    badges.push(`${client.allowedRoles.length} role${client.allowedRoles.length === 1 ? "" : "s"} ${mode}`);
  }
  const restrictedLinks = (client.links ?? []).filter((l) => l.limitSource).length;
  if (restrictedLinks > 0) badges.push(`${restrictedLinks} restricted`);
  return badges;
}

function ServiceBadges({ client }: { client: OrganisationClientResponse }) {
  if (client.services.length === 0) return <span className="text-sm text-muted-foreground">Sign-in only</span>;
  return (
    <div className="flex flex-wrap gap-1">
      {client.services.map((service) => (
        <ToneBadge key={service} tone={service === "PAYMENTS" ? "warning" : "secondary"}>
          {CLIENT_SERVICE_META[service].label}
        </ToneBadge>
      ))}
    </div>
  );
}

/** One client in the clients table: what it is, what it may do, and its actions. */
export function OrgClientRow({ client, actions }: { client: OrganisationClientResponse; actions: OrgClientRowActions }) {
  const auth = authLabel(client);
  return (
      <TableRow>
        <TableCell>
          <p className="truncate text-sm font-medium">{client.name}</p>
          <div className="flex items-center gap-1">
            <span className="truncate font-mono text-xs text-muted-foreground">
              {client.clientKey}
            </span>
            <CopyButton
              value={client.clientKey}
              label={`Copy client key for ${client.name}`}
              className="size-6"
            />
          </div>
        </TableCell>
        <TableCell>
          <ToneBadge tone={CLIENT_TYPE_TONE[client.type]}>
            {CLIENT_TYPE_META[client.type].label}
          </ToneBadge>
        </TableCell>
        <TableCell>
          <div className="flex flex-wrap gap-1">
            <ToneBadge tone={auth.tone}>{auth.label}</ToneBadge>
            {restrictionBadges(client).map((badge) => (
              <ToneBadge key={badge} tone="warning">{badge}</ToneBadge>
            ))}
          </div>
        </TableCell>
        <TableCell className="hidden md:table-cell">
          <ServiceBadges client={client} />
        </TableCell>
        <TableCell className="hidden max-w-[200px] text-sm text-muted-foreground lg:table-cell">
          {(client.links ?? []).length > 0 ? (
            <div className="space-y-0.5">
              <span className="flex items-center gap-1">
                <Link className="h-3 w-3" />
                {(client.links ?? []).length} link{(client.links ?? []).length === 1 ? "" : "s"}
              </span>
              {(client.links ?? []).some((l) => l.limitSource) && (
                <span className="text-[11px] text-warning">
                  {(client.links ?? []).filter((l) => l.limitSource).length} source-restricted
                </span>
              )}
            </div>
          ) : (
            "None"
          )}
        </TableCell>
        <TableCell>
          <EnabledBadge enabled={client.enabled} />
        </TableCell>
        <TableCell className="hidden text-sm text-muted-foreground md:table-cell">
          {formatDate(client.createdAt)}
        </TableCell>
        <TableCell>
          <div className="flex items-center justify-end gap-1">
            <Button
              variant="ghost"
              size="icon"
              aria-label={`Edit ${client.name}`}
              onClick={actions.onEdit}
            >
              <Pencil />
            </Button>
            <Button
              variant="ghost"
              size="icon"
              aria-label={`Links for ${client.name}`}
              onClick={actions.onLinks}
            >
              <Link />
            </Button>
            <Button
              variant="ghost"
              size="icon"
              aria-label={`Effective settings for ${client.name}`}
              title="Effective settings"
              onClick={actions.onEffective}
            >
              <Gauge />
            </Button>
            <Button
              variant="ghost"
              size="icon"
              aria-label={`Settings for ${client.name}`}
              onClick={actions.onSettings}
            >
              <Settings />
            </Button>
            {client.requireAuthentication ? (
              <Button
                variant="ghost"
                size="icon"
                aria-label={`Rotate token for ${client.name}`}
                onClick={actions.onRotate}
              >
                <RefreshCw />
              </Button>
            ) : null}
            <Button
              variant="ghost"
              size="icon"
              aria-label={`Delete ${client.name}`}
              onClick={actions.onDelete}
            >
              <Trash2 />
            </Button>
          </div>
        </TableCell>
      </TableRow>
  );
}
