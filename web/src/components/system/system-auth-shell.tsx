import { AuthShell } from "@/components/auth/auth-shell";

const SYSTEM_ASIDE = {
  heading: "The whole installation, in one place.",
  description: "Every platform, its services and its members. Changes made here are recorded in each platform's audit log.",
  label: "System owner",
};

/** The sign-in layout, with the owner console's own panel text. */
export function SystemAuthShell(props: { title: string; subtitle: string; children: React.ReactNode }) {
  return <AuthShell {...props} aside={SYSTEM_ASIDE} />;
}
