import { cn } from "@/lib/utils";
import { NEXX_LOGO_PATHS, NEXX_LOGO_VIEWBOX } from "./nexx-logo-paths";

/** The Nexxserve emblem, drawn in the current text colour: white on black, black on white. */
export function NexxLogo({ size = 24, className }: { size?: number; className?: string }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox={NEXX_LOGO_VIEWBOX}
      fill="currentColor"
      aria-hidden="true"
      className={cn("shrink-0", className)}
    >
      {NEXX_LOGO_PATHS.map((d) => (
        <path key={d.slice(0, 16)} d={d} />
      ))}
    </svg>
  );
}

/** The emblem and the "Nexx" name; with `byline`, also "by Nexxserve" beneath. */
export function NexxBrand({
  size = 24,
  byline = false,
  className,
}: {
  size?: number;
  byline?: boolean;
  className?: string;
}) {
  return (
    <span className={cn("inline-flex items-center gap-2.5", className)}>
      <NexxLogo size={size} />
      <span className="flex flex-col leading-none">
        <span className="text-[16px] font-semibold tracking-tight">Nexx</span>
        {byline ? <span className="mt-1 text-[11px] opacity-60">by Nexxserve</span> : null}
      </span>
    </span>
  );
}
