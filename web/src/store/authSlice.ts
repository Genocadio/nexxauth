import { createSlice, type PayloadAction } from "@reduxjs/toolkit";
import type { AuthResponse, PlatformUserResponse } from "@/types/api";

/**
 * Platform auth session (the console). The org portal session is not stored
 * here — it lives in httpOnly cookies managed by the Next proxy, the session
 * route handler and the org server actions.
 */
export interface PlatformSession extends AuthResponse {
  /** Epoch ms of when the session was established. */
  loginAt: number;
  /** The platform the console is working in, picked from `user.platforms`. */
  activePlatformSlug?: string;
}

interface AuthState {
  platformSession: PlatformSession | null;
}

const initialState: AuthState = {
  platformSession: null,
};

const authSlice = createSlice({
  name: "auth",
  initialState,
  reducers: {
    setPlatformSession(state, action: PayloadAction<PlatformSession>) {
      state.platformSession = action.payload;
    },
    setPlatformUser(state, action: PayloadAction<PlatformUserResponse>) {
      if (state.platformSession) state.platformSession.user = action.payload;
    },
    setActivePlatform(state, action: PayloadAction<string>) {
      if (state.platformSession) state.platformSession.activePlatformSlug = action.payload;
    },
    clearPlatformSession(state) {
      state.platformSession = null;
    },
  },
});

export const { setPlatformSession, setPlatformUser, setActivePlatform, clearPlatformSession } =
  authSlice.actions;
export default authSlice.reducer;

/** The account's platforms; a session stored before memberships existed has none listed. */
export function platformsOf(session: PlatformSession | null) {
  return session?.user.platforms ?? [];
}

/** The platform the console works in: the chosen one while the account still
 * belongs to it, otherwise its first platform (undefined when it has none). */
export function platformSlugOf(session: PlatformSession | null): string | undefined {
  const platforms = platformsOf(session);
  const active = platforms.find((p) => p.slug === session?.activePlatformSlug);
  return (active ?? platforms[0])?.slug;
}
