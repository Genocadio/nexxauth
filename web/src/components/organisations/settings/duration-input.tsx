"use client";

import { FormField } from "@/components/shared/form-field";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { DURATION_UNITS, type DurationUnit } from "@/lib/constants";

// ---------------------------------------------------------------------------
// Duration value + unit picker helper
// ---------------------------------------------------------------------------

interface DurationInputProps {
  label: string;
  htmlFor: string;
  value: number;
  unit: DurationUnit;
  onValueChange: (value: number) => void;
  onUnitChange: (unit: DurationUnit) => void;
  error?: string;
  hint?: string;
}

export function DurationInput({
  label,
  htmlFor,
  value,
  unit,
  onValueChange,
  onUnitChange,
  error,
  hint,
}: DurationInputProps) {
  return (
    <FormField label={label} htmlFor={htmlFor} error={error} hint={hint}>
      <div className="flex items-center gap-2">
        <Input
          id={htmlFor}
          type="number"
          min={1}
          value={value}
          onChange={(e) => onValueChange(Number(e.target.value))}
          className="w-24"
        />
        <Select value={unit} onValueChange={(v) => onUnitChange(v as DurationUnit)}>
          <SelectTrigger aria-label={`${label} unit`}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {DURATION_UNITS.map((u) => (
              <SelectItem key={u.value} value={u.value}>
                {u.label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>
    </FormField>
  );
}
