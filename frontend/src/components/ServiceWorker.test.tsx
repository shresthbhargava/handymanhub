// @vitest-environment jsdom
import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ServiceWorker } from "./ServiceWorker";

const register = vi.fn(() => Promise.resolve());

beforeEach(() => {
  vi.stubEnv("NODE_ENV", "production");
  Object.defineProperty(navigator, "serviceWorker", {
    configurable: true,
    value: { register, ready: new Promise(() => {}), controller: null },
  });
});

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  register.mockClear();
  window.history.replaceState(null, "", "/");
});

describe("ServiceWorker", () => {
  it("registersOnTheAppsPages", () => {
    window.history.replaceState(null, "", "/login/");
    render(<ServiceWorker />);

    expect(register).toHaveBeenCalledWith("/sw.js");
  });

  it("isNotRegisteredOnThePublicVerifyPage", () => {
    for (const path of ["/verify/", "/verify"]) {
      window.history.replaceState(null, "", `${path}#aaa.bbb.ccc`);
      render(<ServiceWorker />);
      cleanup();
    }

    expect(register).not.toHaveBeenCalled();
  });
});
