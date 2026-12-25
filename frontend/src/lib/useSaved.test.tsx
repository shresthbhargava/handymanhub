// @vitest-environment jsdom
import "fake-indexeddb/auto";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { openDb } from "./db";
import { SessionStore } from "./session/session";
import { useSaved } from "./useSaved";

const request = vi.hoisted(() => vi.fn());
// One object for every render, as the real provider's is.
vi.mock("./services", async () => {
  const { SessionStore } = await import("./session/session");
  const services = { api: { request }, session: new SessionStore() };
  return { useServices: () => services };
});

const PATH = "/api/v1/pilot/workers";
const KEY = `saved:7:${PATH}`;
const session = new SessionStore();
const logIn = (userId: number) => session.save({ userId, role: "MENTOR", name: "M", refreshToken: "r" });
const saved = async () => (await openDb()).get("session", KEY);

afterEach(async () => {
  cleanup();
  await session.clear();
});

/** Starts a load, and returns what answers it. */
async function startLoad() {
  let answer!: (data: unknown) => void;
  request.mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));
  const view = renderHook(() => useSaved<string[]>(7, PATH, 0));
  await waitFor(() => expect(request).toHaveBeenCalled());
  request.mockClear();
  return {
    view,
    finish: async (data: unknown) => {
      await act(async () => answer(data));
      await waitFor(() => expect(view.result.current.data).toEqual(data));
      // Behind any write the load made.
      await act(async () => void (await saved()));
    },
  };
}

describe("useSaved", () => {
  it("savesForTheUserStillSignedIn", async () => {
    await logIn(7);
    const load = await startLoad();
    await load.finish(["a"]);
    await waitFor(async () => expect(await saved()).toEqual(["a"]));
  });

  it("aLoadFinishingAfterLogoutDoesNotWriteBack", async () => {
    await logIn(7);
    const afterLogout = await startLoad();
    await session.clear();
    await afterLogout.finish(["a"]);
    expect(await saved()).toBeUndefined();

    await logIn(7);
    const afterAnotherLogin = await startLoad();
    await session.clear();
    await logIn(8);
    await afterAnotherLogin.finish(["b"]);
    expect(await saved()).toBeUndefined();
  });
});
