import type { Metadata } from "next";
import { InvitationView } from "@/components/invitations/invitation-view";

// The path carries the invitation's secret token: never send it on as a referrer.
export const metadata: Metadata = { referrer: "no-referrer" };

export default async function InvitationPage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  return <InvitationView token={token} />;
}
