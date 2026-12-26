import { Check } from "lucide-react";
import { INVITEE_JOURNEY, OWNER_JOURNEY, journeyPosition, type InviteeStep, type OwnerStep } from "@/lib/setup-journey";
import { cn } from "@/lib/utils";

interface JourneyProgressProps<T extends string> {
  steps: readonly T[];
  current: T;
  /** The journey's name, read out to screen readers. */
  label: string;
}

/** "1 Account ✓ — 2 Platform — 3 Services …": which setup step this page is. */
export function JourneyProgress<T extends string>({ steps, current, label }: JourneyProgressProps<T>) {
  const at = journeyPosition(steps, current);
  return (
    <nav aria-label={label}>
      <ol className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[12px]">
        {steps.map((step, index) => {
          const done = index < at;
          const active = index === at;
          return (
            <li key={step} className="flex items-center gap-2">
              <span
                aria-current={active ? "step" : undefined}
                className={cn(
                  "inline-flex items-center gap-1.5",
                  active ? "font-medium text-foreground" : done ? "text-foreground/80" : "text-muted-foreground",
                )}
              >
                <span
                  className={cn(
                    "flex size-5 items-center justify-center rounded-full border text-[10px]",
                    done && "border-primary bg-primary text-primary-foreground",
                    active && "border-primary text-primary",
                  )}
                >
                  {done ? <Check className="size-3" aria-hidden="true" /> : index + 1}
                </span>
                {step}
                {done ? <span className="sr-only">(done)</span> : null}
              </span>
              {index < steps.length - 1 ? <span aria-hidden="true" className="h-px w-4 bg-border" /> : null}
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

/** Sign up → create a platform → choose its services → first organisation. */
export function OwnerProgress({ current }: { current: OwnerStep }) {
  return <JourneyProgress steps={OWNER_JOURNEY} current={current} label="Platform setup" />;
}

/** Invitation → account → join → start. */
export function InviteeProgress({ current }: { current: InviteeStep }) {
  return <JourneyProgress steps={INVITEE_JOURNEY} current={current} label="Joining a platform" />;
}
