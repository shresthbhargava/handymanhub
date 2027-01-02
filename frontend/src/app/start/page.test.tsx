// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { Session } from "@/lib/session/session";
import StartPage from "./page";

const replace = vi.hoisted(() => vi.fn());
const state = vi.hoisted(() => ({ session: undefined as Session | null | undefined }));

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useStoredSession: () => state.session,
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }) }));

const renderStart = () => render(<StartPage />, { wrapper: I18nProvider });

beforeEach(() => {
  state.session = undefined;
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.unstubAllEnvs();
});

// Where the installed app opens (manifest start_url): never the marketing page.
describe("start", () => {
  it("showsLoadingWhileTheSessionIsBeingRead", () => {
    renderStart();
    expect(screen.getByRole("status").textContent).toBe(hi.common.loading);
    expect(replace).not.toHaveBeenCalled();
  });

  it("sendsASignedInWorkerToTheirHome", () => {
    state.session = { userId: 1, role: "WORKER", name: "Asha", refreshToken: "r" };
    renderStart();
    expect(replace).toHaveBeenCalledWith("/worker/");
    expect(screen.getByRole("status").textContent).toBe(hi.common.loading);
  });

  it("sendsASignedInCustomerToTheirHome", () => {
    state.session = { userId: 2, role: "CUSTOMER", name: "Meena", refreshToken: "r" };
    renderStart();
    expect(replace).toHaveBeenCalledWith("/");
  });

  it("sendsACustomerToTheCustomerScreensWhenTheMarketplaceIsOpen", () => {
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    state.session = { userId: 2, role: "CUSTOMER", name: "Meena", refreshToken: "r" };
    renderStart();
    expect(replace).toHaveBeenCalledWith("/customer/home/");
  });

  it("sendsASignedOutVisitorToLogIn", () => {
    state.session = null;
    renderStart();
    expect(replace).toHaveBeenCalledWith("/login/");
  });
});
