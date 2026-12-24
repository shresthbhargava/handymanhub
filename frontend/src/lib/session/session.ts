import type { Role } from "../api/types";
import { openDb } from "../db";

export type Session = { userId: number; role: Role; name: string; refreshToken: string };

// Memory only: never written to storage.
let accessToken: string | null = null;
// Whose it is. Another tab can change the stored session without changing this.
let accessTokenUserId: number | null = null;

export function getAccessToken(): string | null {
  return accessToken;
}

export function getAccessTokenUserId(): number | null {
  return accessTokenUserId;
}

/** A token set without its user is never sent for a request made `asUser`. */
export function setAccessToken(token: string | null, userId: number | null = null): void {
  accessToken = token;
  accessTokenUserId = token === null ? null : userId;
}

/** The signed-in user, kept in IndexedDB so the app can resume after a restart. */
export class SessionStore {
  async load(): Promise<Session | null> {
    return (await (await openDb()).get("session", "current")) ?? null;
  }

  async save(session: Session): Promise<void> {
    await (await openDb()).put("session", session, "current");
  }

  /** Forgets both tokens. */
  async clear(): Promise<void> {
    setAccessToken(null);
    await (await openDb()).delete("session", "current");
  }
}
