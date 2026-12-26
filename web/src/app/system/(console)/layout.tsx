import type { Metadata } from "next";
import { SystemShell } from "@/components/system/system-shell";

export const metadata: Metadata = { title: "System owner", robots: { index: false, follow: false } };

export default function SystemConsoleLayout({ children }: { children: React.ReactNode }) {
  return <SystemShell>{children}</SystemShell>;
}
