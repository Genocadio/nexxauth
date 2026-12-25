"use client";

import { Badge } from "@/components/ui/badge";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useOrgClientEffective } from "@/hooks/queries";
import { formatDuration } from "@/lib/constants";
import type { EffectiveClientSettings } from "@/types/api";
import { CLIENT_SERVICE_META } from "@/types/enums";
import { getErrorMessage } from "@/types/errors";

interface OrgClientEffectiveDialogProps {
  organisationId: number;
  client: { clientKey: string; name: string } | null;
  onClose: () => void;
}

type Inherited = EffectiveClientSettings["accessTokenTtlSeconds"];

/**
 * What a client really does once the organisation's defaults are filled in: the
 * answer to "why can this app (not) do X?" without reading two settings pages.
 */
export function OrgClientEffectiveDialog({ organisationId, client, onClose }: OrgClientEffectiveDialogProps) {
  const effective = useOrgClientEffective(organisationId, client?.clientKey ?? null);
  const e = effective.data;

  return (
    <Dialog open={client !== null} onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>Effective settings</DialogTitle>
          <DialogDescription>
            What <span className="font-medium text-foreground">{client?.name}</span> really does, with this
            organisation&apos;s defaults filled in.
          </DialogDescription>
        </DialogHeader>
        {effective.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p> : null}
        {effective.error ? <p className="text-sm text-destructive">{getErrorMessage(effective.error)}</p> : null}
        {e ? <EffectiveFacts e={e} /> : null}
      </DialogContent>
    </Dialog>
  );
}

function EffectiveFacts({ e }: { e: EffectiveClientSettings }) {
  return (
    <dl className="divide-y text-[13px]">
      <Row label="Status">{e.enabled ? "Enabled" : "Disabled"} · {e.requireAuthentication ? "token required" : "sign-in only"}</Row>
      <Row label="Services">
        {e.services.length === 0
          ? "End-user sign-in only"
          : e.services.map((s) => <Badge key={s} variant="secondary" className="mr-1">{CLIENT_SERVICE_META[s].label}</Badge>)}
      </Row>
      <Row label="Access token"><InheritedValue value={e.accessTokenTtlSeconds} format={formatDuration} /></Row>
      <Row label="Refresh token"><InheritedValue value={e.refreshTokenTtlSeconds} format={formatDuration} /></Row>
      <Row label="Sessions per user"><InheritedValue value={e.maxSessionsPerUser} format={String} /></Row>
      <Row label="End users may">
        {[e.allowLogin && "sign in", e.allowRegister && "register"].filter(Boolean).join(", ") || "neither sign in nor register"}
        {e.requireMfa ? " · two-step required" : ""}
        {e.captchaRequired ? " · captcha" : ""}
      </Row>
      <Row label="Sign-in methods">{listOrAny(e.allowedAuthMethods, "Any the organisation allows")}</Row>
      <Row label="Roles">
        {e.roleRestrictionMode === "NONE"
          ? "Any role"
          : `${e.roleRestrictionMode === "ALLOWLIST" ? "Only" : "Not"}: ${e.restrictedRoles.join(", ")}`}
      </Row>
      <Row label="IP addresses">
        {listOrAny(e.ipAllowlist, "Any")}
        {e.ipDenylist.length > 0 ? ` · blocked: ${e.ipDenylist.join(", ")}` : ""}
      </Row>
      <Row label="Countries">
        {listOrAny(e.allowedCountries, "Any")}
        {e.deniedCountries.length > 0 ? ` · blocked: ${e.deniedCountries.join(", ")}` : ""}
      </Row>
      <Row label="Browser origins (CORS)">{listOrAny(e.corsOrigins, "None")}</Row>
    </dl>
  );
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[10rem_1fr] gap-3 py-2">
      <dt className="text-muted-foreground">{label}</dt>
      <dd className="min-w-0 break-words">{children}</dd>
    </div>
  );
}

function InheritedValue({ value, format }: { value: Inherited; format: (n: number) => string }) {
  return (
    <>
      {format(value.value)}{" "}
      <span className="text-xs text-muted-foreground">
        {value.source === "CLIENT" ? "(set on this client)" : "(organisation default)"}
      </span>
    </>
  );
}

function listOrAny(values: string[], empty: string): string {
  return values.length === 0 ? empty : values.join(", ");
}
