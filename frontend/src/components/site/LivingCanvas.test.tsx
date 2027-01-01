// @vitest-environment jsdom
import { act, cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LivingCanvas } from "./LivingCanvas";

// Frames asked for and not yet run or cancelled.
let frames: Map<number, FrameRequestCallback>;
let nextFrame: number;
let observers: FakeObserver[];
let visibility: DocumentVisibilityState;
// What the canvas paints with: filled glow only, never a stroked line.
const fillRect = vi.fn();
const stroke = vi.fn();
const lineTo = vi.fn();
const createRadialGradient = vi.fn(() => ({ addColorStop: () => {} }));
const drawing = { fillRect, stroke, lineTo, createRadialGradient };

class FakeObserver {
  disconnected = false;
  constructor(private readonly callback: IntersectionObserverCallback) {
    observers.push(this);
  }
  observe() {}
  disconnect() {
    this.disconnected = true;
  }
  /** The canvas scrolls into or out of view. */
  report(isIntersecting: boolean) {
    act(() => this.callback([{ isIntersecting } as IntersectionObserverEntry], this as unknown as IntersectionObserver));
  }
}

const runFrame = () => {
  const [id, callback] = frames.entries().next().value!;
  frames.delete(id);
  act(() => callback(performance.now()));
};

const setVisibility = (state: DocumentVisibilityState) => {
  visibility = state;
  act(() => {
    document.dispatchEvent(new Event("visibilitychange"));
  });
};

const reducedMotion = (matches: boolean) =>
  vi.stubGlobal("matchMedia", (query: string) => ({ matches, media: query }) as MediaQueryList);

beforeEach(() => {
  frames = new Map();
  nextFrame = 1;
  observers = [];
  visibility = "visible";
  vi.stubGlobal("requestAnimationFrame", (callback: FrameRequestCallback) => {
    frames.set(nextFrame, callback);
    return nextFrame++;
  });
  vi.stubGlobal("cancelAnimationFrame", (id: number) => frames.delete(id));
  vi.stubGlobal("IntersectionObserver", FakeObserver);
  vi.spyOn(document, "visibilityState", "get").mockImplementation(() => visibility);
  // jsdom has no canvas drawing: any context method is a no-op.
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(
    () =>
      new Proxy(drawing, {
        get: (target, key) => (key in target ? target[key as keyof typeof drawing] : () => {}),
        set: () => true,
      }) as never,
  );
  reducedMotion(false);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("LivingCanvas", () => {
  it("paintsSoftGlowAndNoLines", () => {
    for (const tone of ["dark", "light"] as const) {
      render(<LivingCanvas tone={tone} />);
      expect(createRadialGradient).toHaveBeenCalled();
      expect(fillRect).toHaveBeenCalled();
      expect(stroke).not.toHaveBeenCalled();
      expect(lineTo).not.toHaveBeenCalled();
      cleanup();
      vi.clearAllMocks();
    }
  });

  it("drawsAStillFrameButRunsNoLoopUntilItIsOnScreen", () => {
    render(<LivingCanvas />);
    expect(fillRect).toHaveBeenCalled();
    expect(frames.size).toBe(0);

    observers[0].report(false);
    expect(frames.size).toBe(0);

    observers[0].report(true);
    expect(frames.size).toBe(1);
    runFrame();
    expect(frames.size).toBe(1);
  });

  it("stopsWhenScrolledOffScreenAndStartsAgainWhenBack", () => {
    render(<LivingCanvas />);
    observers[0].report(true);
    runFrame();

    observers[0].report(false);
    expect(frames.size).toBe(0);

    observers[0].report(true);
    expect(frames.size).toBe(1);
  });

  it("stopsInAHiddenTabAndStartsAgainWhenShown", () => {
    render(<LivingCanvas />);
    observers[0].report(true);

    setVisibility("hidden");
    expect(frames.size).toBe(0);

    // Scrolling while hidden does not start it either.
    observers[0].report(true);
    expect(frames.size).toBe(0);

    setVisibility("visible");
    expect(frames.size).toBe(1);
  });

  it("drawsOneStillFrameWithReducedMotion", () => {
    reducedMotion(true);
    render(<LivingCanvas />);
    observers[0].report(true);
    expect(fillRect).toHaveBeenCalled();
    expect(frames.size).toBe(0);
  });

  it("stopsAndLetsGoOfTheObserverWhenUnmounted", () => {
    const { unmount } = render(<LivingCanvas />);
    observers[0].report(true);
    unmount();
    expect(frames.size).toBe(0);
    expect(observers[0].disconnected).toBe(true);

    setVisibility("hidden");
    setVisibility("visible");
    expect(frames.size).toBe(0);
  });
});
