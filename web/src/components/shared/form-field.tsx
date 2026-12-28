import type { ReactNode } from "react";
import { Label } from "@/components/ui/label";

interface FormFieldProps {
  label: string;
  htmlFor?: string;
  error?: string;
  hint?: string;
  /** Shown at the end of the label's line, such as a "Forgot password?" link. */
  action?: ReactNode;
  children: ReactNode;
}

export function FormField({ label, htmlFor, error, hint, action, children }: FormFieldProps) {
  return (
    <div className="space-y-1.5">
      {action ? (
        <div className="flex items-center justify-between gap-2">
          <Label htmlFor={htmlFor}>{label}</Label>
          {action}
        </div>
      ) : (
        <Label htmlFor={htmlFor}>{label}</Label>
      )}
      {children}
      {error ? <p className="text-xs font-medium text-destructive">{error}</p> : hint ? (
        <p className="text-xs text-muted-foreground">{hint}</p>
      ) : null}
    </div>
  );
}
