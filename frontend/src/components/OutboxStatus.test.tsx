// @vitest-environment jsdom
import { act, cleanup, render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { OutboxItem } from "@/lib/outbox/outbox";
import { OutboxStatus, useOutbox } from "./OutboxStatus";

const outbox = vi.hoisted(() => {
  const listeners = new Set<() => void>();
  return {
    activeId: null as string | null,
    items: [] as object[],
    listeners,
    list: vi.fn(async () => [...outbox.items]),
    drain: vi.fn(async () => {}),
    wakeNetworkWaiting: vi.fn(async () => {}),
    discard: vi.fn(async () => {}),
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    },
  };
});
vi.mock("@/lib/services", () => ({ useServices: () => ({ outbox }) }));

const item = (id: string, extra: Partial<OutboxItem>) => ({ id, taskId: 1, stage: "DRAFT_PENDING", ...extra });

function Triggers() {
  useOutbox(7);
  return null;
}

const tick = (ms = 0) => act(() => vi.advanceTimersByTimeAsync(ms));
const goOnline = async () => {
  window.dispatchEvent(new Event("online"));
  await tick();
};
const change = async (items: object[]) => {
  outbox.items = items;
  await act(async () => outbox.listeners.forEach((listener) => listener()));
};

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe("drain triggers", () => {
  it("wakesNetworkWaitingItemsBeforeTheFirstDrain", async () => {
    outbox.items = [];
    let woken!: () => void;
    outbox.wakeNetworkWaiting.mockReturnValueOnce(new Promise<void>((resolve) => (woken = resolve)));

    render(<Triggers />);

    expect(outbox.wakeNetworkWaiting).toHaveBeenCalledWith(7);
    // A drain begun before the wake is stored would still find the item backing off.
    expect(outbox.drain).not.toHaveBeenCalled();
    await act(async () => woken());
    expect(outbox.drain).toHaveBeenCalledWith(7);
  });

  it("drainsOnMountThenOnlineAndEvery30sOnlyWhileSomethingIsPending", async () => {
    vi.useFakeTimers();
    outbox.items = [item("a", {})];
    const view = render(<Triggers />, { wrapper: StrictMode });
    await tick();
    expect(vi.getTimerCount()).toBe(1);
    outbox.drain.mockClear();
    outbox.wakeNetworkWaiting.mockClear();

    await tick(30_000);
    expect(outbox.drain).toHaveBeenCalledTimes(1);
    await goOnline();
    expect(outbox.wakeNetworkWaiting).toHaveBeenCalledTimes(1);
    expect(outbox.drain).toHaveBeenCalledTimes(2);

    await change([item("a", { stage: "DONE" }), item("b", { stage: "FAILED" })]);
    expect(vi.getTimerCount()).toBe(0);
    await goOnline();
    expect(outbox.drain).toHaveBeenCalledTimes(2);

    await change([item("c", {})]);
    view.unmount();
    expect(vi.getTimerCount()).toBe(0);
    expect(outbox.listeners.size).toBe(0);
    await goOnline();
    expect(outbox.drain).toHaveBeenCalledTimes(2);
  });
});

describe("OutboxStatus", () => {
  it("countsEachStateAndNeverShowsLastError", () => {
    const items = [
      item("a", {}),
      item("b", {}),
      item("c", { stage: "FAILED", lastError: "Evidence was withdrawn", lastErrorCode: "WITHDRAWN" }),
      item("d", { stage: "FAILED", lastError: "HTTP 400" }),
    ] as OutboxItem[];

    render(<OutboxStatus items={items} activeId="b" taskName={() => "काम"} />, { wrapper: I18nProvider });

    const text = document.body.textContent!;
    for (const [message, count] of [[hi.outbox.pending, 1], [hi.outbox.sending, 1], [hi.outbox.failed, 2]] as const) {
      expect(text).toContain(message.replace("{count}", String(count)));
    }
    expect(screen.getByText(hi.outbox.errors.WITHDRAWN)).toBeDefined();
    expect(screen.getByText(hi.outbox.errors.generic)).toBeDefined();
    expect(text).not.toMatch(/withdrawn|HTTP/);
    vi.spyOn(window, "confirm").mockReturnValueOnce(false).mockReturnValueOnce(true);
    const [discard] = screen.getAllByRole("button", { name: hi.outbox.discard });
    discard.click();
    expect(outbox.discard).not.toHaveBeenCalled();
    discard.click();
    expect(outbox.discard).toHaveBeenCalledWith("c");
  });
});
