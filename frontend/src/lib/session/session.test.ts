import "fake-indexeddb/auto";
import { deleteDB } from "idb";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { openDb } from "../db";
import { getAccessToken, SessionStore, setAccessToken, type Session } from "./session";

const asha: Session = { userId: 7, role: "WORKER", name: "Asha", refreshToken: "r1" };

describe("openDb", () => {
  beforeEach(async () => {
    await deleteDB("hunarsetu");
  });

  it("createsTheStoresTheAppUses", async () => {
    const db = await openDb();
    expect(db.name).toBe("hunarsetu");
    expect(db.version).toBe(1);
    expect([...db.objectStoreNames]).toEqual(["outbox", "photos", "session"]);
    const tx = db.transaction(["outbox", "photos", "session"]);
    expect(tx.objectStore("outbox").keyPath).toBe("id");
    expect(tx.objectStore("outbox").index("byOwner").keyPath).toBe("ownerUserId");
    expect(tx.objectStore("photos").keyPath).toBe("key");
    expect(tx.objectStore("session").keyPath).toBeNull();
  });
});

describe("SessionStore", () => {
  const store = new SessionStore();

  beforeEach(async () => {
    await deleteDB("hunarsetu");
    setAccessToken(null);
  });

  it("loadsNullWhenNothingIsSaved", async () => {
    expect(await store.load()).toBeNull();
  });

  it("savesUnderCurrentAndLoadsInAnotherInstance", async () => {
    await store.save(asha);
    expect(await new SessionStore().load()).toEqual(asha);
    expect(await (await openDb()).get("session", "current")).toEqual(asha);
  });

  it("clearForgetsTheSessionAndTheAccessToken", async () => {
    await store.save(asha);
    setAccessToken("a1");
    await store.clear();
    expect(await store.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
  });
});

describe("SessionStore.clear", () => {
  it("clearForgetsTheUnfinishedListing", async () => {
    const removeItem = vi.fn();
    vi.stubGlobal("sessionStorage", { removeItem });
    await new SessionStore().clear();
    expect(removeItem).toHaveBeenCalledWith("hunarsetu.pendingListing");
    vi.unstubAllGlobals();
  });

  it("clearDeletesEverySavedKey", async () => {
    const db = await openDb();
    const store = new SessionStore();
    await store.save(asha);
    const saved = ["saved:7:/api/v1/me/evidence", "saved:8:/api/v1/pilot/workers", "saved:"];
    // The task list is public, and "saved" alone is not one of the keys.
    for (const key of [...saved, "tasks", "saved", "savee"]) await db.put("session", [], key);

    await store.clear();

    expect(await db.getAllKeys("session")).toEqual(["saved", "savee", "tasks"]);
  });
});
