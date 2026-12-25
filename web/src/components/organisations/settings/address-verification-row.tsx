"use client";

import type { LucideIcon } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";

interface AddressVerificationRowProps {
  label: string;
  icon: LucideIcon;
  /** What the switch does, up to the action name shown after it. */
  description: string;
  /** The action unverified accounts get, e.g. VERIFY_EMAIL. */
  action: string;
  enabled: boolean;
  mandatoryOnRegister: boolean;
  /** Live accounts still unverified and not yet asked to verify at next login. */
  unverifiedNotRequired: number;
  disabled: boolean;
  onToggle: (value: boolean) => void;
  onRequireForExisting: () => void;
}

/** Email or phone verification: its switch, whether it is mandatory, and a way to require it of existing accounts. */
export function AddressVerificationRow({
  label,
  icon: Icon,
  description,
  action,
  enabled,
  mandatoryOnRegister,
  unverifiedNotRequired,
  disabled,
  onToggle,
  onRequireForExisting,
}: AddressVerificationRowProps) {
  return (
    <div className="flex items-start justify-between gap-4 rounded-lg border p-3">
      <div className="space-y-1.5">
        <div className="flex items-center gap-2">
          <Label className="text-sm font-medium flex items-center gap-1.5">
            <Icon className="h-3.5 w-3.5 text-muted-foreground" /> {label}
          </Label>
          {enabled ? (
            <Badge variant="outline" className="text-[10px] px-1.5 py-0">
              {mandatoryOnRegister ? "Mandatory on Register" : "Optional"}
            </Badge>
          ) : null}
        </div>
        <p className="text-xs text-muted-foreground">
          {description} <code className="font-mono text-[11px]">{action}</code>.
        </p>
        {enabled && unverifiedNotRequired > 0 ? (
          <div className="pt-1">
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={disabled}
              className="h-7 text-xs"
              onClick={onRequireForExisting}
            >
              Require for {unverifiedNotRequired} unverified existing{" "}
              {unverifiedNotRequired === 1 ? "account" : "accounts"}
            </Button>
          </div>
        ) : null}
      </div>
      <Switch checked={enabled} disabled={disabled} onCheckedChange={onToggle} />
    </div>
  );
}
