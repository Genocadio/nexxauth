import Link from "next/link";
import { cn } from "@/lib/utils";

/**
 * The landing page alternates black and white bands, whatever the console's
 * theme: the brand is monochrome, and the emblem follows the text colour, so
 * it is white on black and black on white. That is why this page uses literal
 * black and white rather than the theme tokens.
 */
export type Tone = "black" | "white";

export const TONE = {
  black: { band: "bg-black text-white", muted: "text-white/60", border: "border-white/15" },
  white: { band: "bg-white text-black", muted: "text-black/60", border: "border-black/10" },
} as const;

export function Band({ tone, className, children }: { tone: Tone; className?: string; children: React.ReactNode }) {
  return (
    <section className={cn(TONE[tone].band, className)}>
      <div className="mx-auto w-full max-w-6xl px-4 sm:px-6">{children}</div>
    </section>
  );
}

/** A call to action drawn in the band's opposite colour; `outline` for the secondary one. */
export function BandLink({
  tone,
  href,
  outline = false,
  children,
}: {
  tone: Tone;
  href: string;
  outline?: boolean;
  children: React.ReactNode;
}) {
  const solid = tone === "black" ? "bg-white text-black hover:bg-white/85" : "bg-black text-white hover:bg-black/85";
  const ghost =
    tone === "black"
      ? "border border-white/30 text-white hover:bg-white/10"
      : "border border-black/20 text-black hover:bg-black/5";
  return (
    <Link
      href={href}
      className={cn(
        "inline-flex h-11 items-center justify-center gap-2 rounded-lg px-5 text-[14px] font-medium transition-colors",
        outline ? ghost : solid,
      )}
    >
      {children}
    </Link>
  );
}

export function Eyebrow({ tone, children }: { tone: Tone; children: React.ReactNode }) {
  return <p className={cn("text-[12px] font-medium uppercase tracking-[0.14em]", TONE[tone].muted)}>{children}</p>;
}
