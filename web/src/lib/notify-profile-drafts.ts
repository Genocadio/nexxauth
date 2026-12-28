import type { NotifyProfile } from "@/api/system";

/**
 * Unsaved changes to Nexxnotify provider configs, kept apart from the configs
 * loaded from the server. The page shows the server's list with these laid on
 * top, so reloading the config after one save refreshes that config only:
 * every other unsaved edit, and every config added but not saved, survives.
 */
export interface ProfileDrafts {
  /** Unsaved changes to saved configs, by config id. */
  edits: Record<string, NotifyProfile>;
  /** Configs added on the page and not saved yet, each under a key of its own. */
  added: { key: string; profile: NotifyProfile }[];
}

/** A config as shown: `key` is its id once saved, else its draft key. */
export interface ShownProfile {
  key: string;
  profile: NotifyProfile;
  saved: boolean;
  /** Saved, with changes not saved yet: a test send would use the stored values. */
  edited: boolean;
}

export const NO_DRAFTS: ProfileDrafts = { edits: {}, added: [] };

/** The server's configs with unsaved edits applied, then the unsaved new ones.
 * Edits to a config the server no longer has are dropped. */
export function shownProfiles(server: NotifyProfile[], drafts: ProfileDrafts): ShownProfile[] {
  const saved = server.map((p) => ({ key: p.id, profile: drafts.edits[p.id] ?? p, saved: true, edited: p.id in drafts.edits }));
  const added = drafts.added.map(({ key, profile }) => ({ key, profile, saved: false, edited: false }));
  return [...saved, ...added];
}

/** Applies `update` to the config shown under `key`. */
export function editProfile(
  drafts: ProfileDrafts,
  server: NotifyProfile[],
  key: string,
  update: (p: NotifyProfile) => NotifyProfile,
): ProfileDrafts {
  if (drafts.added.some((a) => a.key === key)) {
    return { ...drafts, added: drafts.added.map((a) => (a.key === key ? { key, profile: update(a.profile) } : a)) };
  }
  const current = drafts.edits[key] ?? server.find((p) => p.id === key);
  if (!current) return drafts;
  return { ...drafts, edits: { ...drafts.edits, [key]: update(current) } };
}

export function addDraftProfile(drafts: ProfileDrafts, key: string, profile: NotifyProfile): ProfileDrafts {
  return { ...drafts, added: [...drafts.added, { key, profile }] };
}

/** Drops the draft under `key`: once it is saved, deleted or discarded. */
export function forgetDraft(drafts: ProfileDrafts, key: string): ProfileDrafts {
  const edits = Object.fromEntries(Object.entries(drafts.edits).filter(([id]) => id !== key));
  return { edits, added: drafts.added.filter((a) => a.key !== key) };
}
