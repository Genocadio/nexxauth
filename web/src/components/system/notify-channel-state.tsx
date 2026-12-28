import { Badge } from "@/components/ui/badge";
import type { ChannelState } from "@/lib/notify-providers";

const STATES: Record<ChannelState, { label: string; className: string }> = {
  on: { label: "On", className: "border-success/30 bg-success/10 text-success" },
  off: { label: "Off", className: "border-border bg-muted text-muted-foreground" },
  "not-set-up": { label: "Not set up", className: "border-warning/30 bg-warning/10 text-warning" },
};

/** A channel's state at a glance: on, off, or not set up yet. */
export function NotifyChannelState({ state }: { state: ChannelState }) {
  const { label, className } = STATES[state];
  return (
    <Badge variant="outline" className={className}>
      {label}
    </Badge>
  );
}
