"use client";

import type { LucideIcon } from "lucide-react";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";

interface FeatureToggleRowProps {
  label: string;
  icon?: LucideIcon;
  description: string;
  checked: boolean;
  disabled: boolean;
  onCheckedChange: (value: boolean) => void;
}

/** One on/off setting: its name, what it does, and its switch. */
export function FeatureToggleRow({ label, icon: Icon, description, checked, disabled, onCheckedChange }: FeatureToggleRowProps) {
  return (
    <div className="flex items-start justify-between gap-4 rounded-lg border p-3">
      <div className="space-y-1">
        <Label className="text-sm font-medium flex items-center gap-1.5">
          {Icon ? <Icon className="h-3.5 w-3.5 text-muted-foreground" /> : null}
          {label}
        </Label>
        <p className="text-xs text-muted-foreground">{description}</p>
      </div>
      <Switch checked={checked} disabled={disabled} onCheckedChange={onCheckedChange} />
    </div>
  );
}
