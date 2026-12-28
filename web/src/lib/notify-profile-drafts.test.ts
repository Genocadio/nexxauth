import { describe, expect, it } from "vitest";
import type { NotifyProfile } from "@/api/system";
import {
  NO_DRAFTS,
  addDraftProfile,
  editProfile,
  forgetDraft,
  shownProfiles,
} from "./notify-profile-drafts";

function profile(id: string, name: string): NotifyProfile {
  return {
    id,
    scope: "global",
    tenant_id: null,
    channel: "email",
    provider: "smtp",
    name,
    config: {},
    enabled: true,
    is_default: false,
  };
}

const rename = (name: string) => (p: NotifyProfile) => ({ ...p, name });
const names = (shown: ReturnType<typeof shownProfiles>) => shown.map((s) => s.profile.name);

describe("notify profile drafts", () => {
  it("keeps other unsaved edits and new configs when the config reloads after one save", () => {
    const server = [profile("a", "A"), profile("b", "B")];
    let drafts = editProfile(NO_DRAFTS, server, "a", rename("A edited"));
    drafts = editProfile(drafts, server, "b", rename("B edited"));
    drafts = addDraftProfile(drafts, "new:1", profile("", "Fresh"));

    // "A" is saved: its draft is dropped and the server returns the new list.
    drafts = forgetDraft(drafts, "a");
    const reloaded = [profile("a", "A edited"), profile("b", "B")];

    expect(names(shownProfiles(reloaded, drafts))).toEqual(["A edited", "B edited", "Fresh"]);
  });

  it("edits a new config under its draft key until it is saved", () => {
    let drafts = addDraftProfile(NO_DRAFTS, "new:1", profile("", "Fresh"));
    drafts = editProfile(drafts, [], "new:1", rename("Renamed"));

    expect(shownProfiles([], drafts)).toEqual([
      { key: "new:1", profile: profile("", "Renamed"), saved: false, edited: false },
    ]);
    expect(shownProfiles([], forgetDraft(drafts, "new:1"))).toEqual([]);
  });

  it("drops edits to a config the server no longer has", () => {
    const drafts = editProfile(NO_DRAFTS, [profile("gone", "Gone")], "gone", rename("Edited"));

    expect(shownProfiles([profile("kept", "Kept")], drafts).map((s) => s.key)).toEqual(["kept"]);
  });

  it("ignores an edit for an unknown key", () => {
    expect(editProfile(NO_DRAFTS, [], "nope", rename("x"))).toBe(NO_DRAFTS);
  });
});
