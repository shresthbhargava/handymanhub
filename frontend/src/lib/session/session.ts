import type { Role } from "../api/types";
import { openDb } from "../db";

export type Session = {
  userId: number;
  role: Role;
  name: string;
  refreshToken: string;
  /** A customer's own customer profile, which a booking names. Only customers have one. */
  customerId?: number;
};

// Memory only: never written to storage.
let accessToken: string | null = null;
// Whose it is. Another tab can change the stored session without changing this.
let accessTokenUserId: number | null = null;

// The server's answers kept for offline use, under keys that all start "saved:".
const savedKey = (userId: number, path: string) => `saved:${userId}:${path}`;
// Every string from "saved:" up to, not including, "saved;", the next one along.
const savedKeys = () => IDBKeyRange.bound("saved:", "saved;", false, true);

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

  /** Forgets both tokens, and everything saved for offline use: a phone may be shared. */
  async clear(): Promise<void> {
    setAccessToken(null);
    const tx = (await openDb()).transaction("session", "readwrite");
    await Promise.all([tx.store.delete("current"), tx.store.delete(savedKeys()), tx.done]);
  }

  async loadSaved<T>(userId: number, path: string): Promise<T | undefined> {
    return (await openDb()).get("session", savedKey(userId, path));
  }

  /** Saves only while this user is still signed in, so nothing comes back after clear(). */
  async keepSaved(userId: number, path: string, data: unknown): Promise<void> {
    const tx = (await openDb()).transaction("session", "readwrite");
    // In one transaction, so that no clear() can come between the check and the write.
    const current: Session | undefined = await tx.store.get("current");
    if (current?.userId === userId) await tx.store.put(data, savedKey(userId, path));
    await tx.done;
  }
}
