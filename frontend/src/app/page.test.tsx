// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/en.json";
import hi from "@/i18n/messages/hi.json";
import type { Session } from "@/lib/session/session";
import Home from "./page";

const replace = vi.hoisted(() => vi.fn());
const state = vi.hoisted(() => ({ session: null as Session | null | undefined }));

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => ({ api: { logout: vi.fn() }, session: { load: vi.fn(async () => state.session) }, outbox: { list: vi.fn(async () => []) } }),
  useStoredSession: () => state.session,
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }) }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const renderHome = () => render(<Home />, { wrapper: I18nProvider });
const hero = () => screen.getByRole("heading", { level: 1 }).closest("section")!;
const customerColumn = () =>
  screen.getByRole("heading", { level: 3, name: hi.landing.roles.customer.title }).closest("article")!;

beforeEach(() => {
  state.session = null;
  window.history.replaceState(null, "", "/");
});

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.clearAllMocks();
  vi.unstubAllEnvs();
});

describe("homepage", () => {
  it("homepageShowsBothActions", () => {
    for (const [messages, locale] of [
      [hi, "hi"],
      [en, "en"],
    ] as const) {
      localStorage.setItem("hunarsetu.locale", locale);
      renderHome();

      expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(messages.landing.title);
      const actions = within(hero());
      expect(actions.getByRole("link", { name: messages.landing.login }).getAttribute("href")).toBe("/login/");
      expect(actions.getByRole("link", { name: messages.landing.verify }).getAttribute("href")).toBe("/verify/");
      cleanup();
    }
  });

  // Anti-goal: the passport is never shown as a certificate, or with a score.
  it("theExamplePassportShowsCountsOnlyAndSaysItIsAnExample", () => {
    renderHome();
    const card = screen.getByRole("figure", { name: hi.landing.card.caption });
    expect(within(card).getByText(hi.landing.card.example)).toBeDefined();
    expect(within(card).getByText(hi.landing.card.countsOnly)).toBeDefined();
    expect(card.textContent).not.toMatch(/लेवल \d|स्कोर:|प्रमाणपत्र है/);
  });

  it("customerCardSaysBookingOpensAfterThePilot", () => {
    renderHome();
    expect(within(customerColumn()).getByText(hi.landing.roles.customer.afterPilot)).toBeDefined();
    cleanup();

    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    renderHome();
    expect(within(customerColumn()).queryByText(hi.landing.roles.customer.afterPilot)).toBeNull();
    expect(within(customerColumn()).getByRole("link", { name: hi.landing.roles.customer.action }).getAttribute("href")).toBe(
      "/login/#customer",
    );
  });

  it("showsTheThreeRolesWithoutNumbers", () => {
    renderHome();
    const titles = screen.getAllByRole("heading", { level: 3 }).map((h) => h.textContent);
    expect(titles).toEqual(
      expect.arrayContaining([hi.landing.roles.worker.title, hi.landing.roles.mentor.title, hi.landing.roles.customer.title]),
    );
    expect(screen.queryByRole("list", { name: /1|2|3/ })).toBeNull();
  });
});

describe("homepage for someone signed in", () => {
  it("sendsASignedInWorkerToTheirHome", () => {
    state.session = { userId: 1, role: "WORKER", name: "Asha", refreshToken: "r" };
    renderHome();
    expect(replace).toHaveBeenCalledWith("/worker/");
    expect(screen.queryByRole("heading", { level: 1 })).toBeNull();
  });

  it("keepsACustomerHereWithTheirNameAndLogOut", () => {
    state.session = { userId: 2, role: "CUSTOMER", name: "Meena", refreshToken: "r" };
    renderHome();
    expect(replace).not.toHaveBeenCalled();
    expect(screen.getByText(hi.landing.signedInAs.replace("{name}", "Meena"))).toBeDefined();
    expect(screen.getByRole("button", { name: hi.common.logout })).toBeDefined();
    expect(within(hero()).queryByRole("link", { name: hi.landing.login })).toBeNull();
  });

  // Offline, the service worker answers an address with no page of its own with
  // this start page (sw.template.js): it must send the visitor on, as it did.
  it("anAddressWithNoPageOfItsOwnSendsTheVisitorOnToLogIn", () => {
    window.history.replaceState(null, "", "/no-such-page/");
    renderHome();
    expect(replace).toHaveBeenCalledWith("/login/");
    cleanup();

    replace.mockClear();
    state.session = { userId: 3, role: "MENTOR", name: "Ravi", refreshToken: "r" };
    renderHome();
    expect(replace).toHaveBeenCalledWith("/mentor/");
  });
});
