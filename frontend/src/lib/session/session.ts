import type { Role } from "../api/types";
import { openDb } from "../db";

export type Session = { userId: number; role: Role; name: string; refreshToken: string };

// Memory only: never written to storage.
let accessToken: string | null = null;

export function getAccessToken(): string | null {
  return accessToken;
}

export function setAccessToken(token: string | null): void {
  accessToken = token;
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
