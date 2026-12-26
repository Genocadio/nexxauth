/**
 * The two ways into the console, each a fixed sequence of steps:
 *
 * - an owner signs up, creates a platform, chooses which services it offers,
 *   then sets up a first organisation;
 * - an invitee opens an invitation, signs in or up with the invited email,
 *   joins the platform and starts from its organisations.
 *
 * Every setup page shows where it sits in its journey with these steps.
 */
export const OWNER_JOURNEY = ["Account", "Platform", "Services", "Organisation"] as const;
export const INVITEE_JOURNEY = ["Invitation", "Account", "Join", "Start"] as const;

export type OwnerStep = (typeof OWNER_JOURNEY)[number];
export type InviteeStep = (typeof INVITEE_JOURNEY)[number];

/** An invitee arrives at sign-in or sign-up with `next` pointing back to the invitation. */
export function isInvitationReturn(next: string | null | undefined): boolean {
  return typeof next === "string" && next.startsWith("/invite/");
}

/** The steps of a journey and the index of the current one. */
export function journeyPosition<T extends string>(steps: readonly T[], current: T): number {
  const index = steps.indexOf(current);
  if (index < 0) throw new Error(`"${current}" is not a step of this journey`);
  return index;
}
