import "fake-indexeddb/auto";
import { deleteDB } from "idb";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ApiClient } from "./api/client";
import { openDb } from "./db";
import { loadTaskCatalogue } from "./tasks";

const TRADES = [{ id: 1, code: "A B", nameEn: "Wiring", nameHi: "वायरिंग" }];
const TASK = { id: 5, code: "T", nameEn: "Socket", nameHi: "सॉकेट" };

function online() {
  return {
    request: vi.fn(async (_method: string, path: string) => (path === "/api/v1/trades" ? TRADES : [TASK])),
  };
}
const offline = { request: vi.fn(async () => Promise.reject(new TypeError("Failed to fetch"))) };
const load = (api: object) => loadTaskCatalogue(api as ApiClient);

afterEach(async () => {
  vi.useRealTimers();
  // The shared connection closes itself for this and reopens on next use.
  await deleteDB("hunarsetu");
});

describe("loadTaskCatalogue", () => {
  it("fetchesEveryTradesTasksAndKeepsThemForOffline", async () => {
    const api = online();
    const expected = { trades: TRADES, tasks: [{ ...TASK, tradeId: 1 }] };

    expect(await load(api)).toEqual(expected);
    expect(api.request).toHaveBeenCalledWith("GET", "/api/v1/trades/A%20B/tasks", undefined, { auth: false });
    expect(await (await openDb()).get("session", "tasks")).toEqual(expected);
    expect(await load(offline)).toEqual(expected);
    // A hung network must not hold up capture when there is a saved list.
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const hung = load({ request: () => new Promise(() => {}) });
    await vi.waitFor(() => expect(vi.getTimerCount()).toBe(1));
    await vi.advanceTimersByTimeAsync(4_000);
    expect(await hung).toEqual(expected);
  });
});

describe("loadTaskCatalogue with nothing saved", () => {
  it("answersNullWhenOffline", async () => {
    expect(await load(offline)).toBeNull();
  });
});
