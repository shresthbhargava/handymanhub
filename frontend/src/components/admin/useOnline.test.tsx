// @vitest-environment jsdom
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useOnline } from "./useOnline";

const request = vi.hoisted(() => vi.fn());
vi.mock("@/lib/services", () => {
  const services = { api: { request } };
  return { useServices: () => services };
});

afterEach(() => {
  cleanup();
  request.mockReset();
});

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => (resolve = r));
  return { promise, resolve };
}

describe("useOnline", () => {
  it("doesNotShowOnePathsAnswerForAnother", async () => {
    const first = deferred<string>();
    const second = deferred<string>();
    request.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const { result, rerender } = renderHook(({ path }) => useOnline<string>(7, path), {
      initialProps: { path: "/a" },
    });
    await act(async () => first.resolve("for a"));
    expect(result.current.data).toBe("for a");

    rerender({ path: "/b" });
    // Loading again, not the old answer.
    expect(result.current.data).toBeUndefined();
    await act(async () => second.resolve("for b"));
    expect(result.current.data).toBe("for b");
  });

  it("aLateAnswerForTheOldPathIsDropped", async () => {
    const first = deferred<string>();
    const second = deferred<string>();
    request.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const { result, rerender } = renderHook(({ path }) => useOnline<string>(7, path), {
      initialProps: { path: "/a" },
    });
    rerender({ path: "/b" });
    await act(async () => second.resolve("for b"));
    await act(async () => first.resolve("for a"));
    expect(result.current.data).toBe("for b");
  });

  it("setDataAndReloadStayWithTheCurrentPath", async () => {
    request.mockResolvedValueOnce("loaded").mockRejectedValueOnce(new Error("offline"));
    const { result } = renderHook(() => useOnline<string>(7, "/a"));
    await waitFor(() => expect(result.current.data).toBe("loaded"));
    act(() => result.current.setData("changed"));
    expect(result.current.data).toBe("changed");
    act(() => result.current.reload());
    await waitFor(() => expect(result.current.data).toBeNull());
    expect(request).toHaveBeenLastCalledWith("GET", "/a", undefined, { asUser: 7, timeoutMs: 30_000 });
  });
});
