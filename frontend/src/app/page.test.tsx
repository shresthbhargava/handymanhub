// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/en.json";
import hi from "@/i18n/messages/hi.json";
import site from "@/i18n/messages/site/hi.json";
import type { Session } from "@/lib/session/session";
import Home from "./page";

const replace = vi.hoisted(() => vi.fn());
const state = vi.hoisted(() => ({ session: null as Session | null | undefined }));

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => ({ api: { logout: vi.fn() }, session: { load: vi.fn(async () => state.session) }, outbox: { list: vi.fn(async () => []) } }),
  useStoredSession: () => state.session,
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }), usePathname: () => "/" }));
vi.mock("@/components/site/siteFonts", () => ({
  displayLatin: { variable: "" },
  instrumentSerif: { variable: "" },
  jetbrainsMono: { variable: "" },
}));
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

  // e2e/login.spec.ts clicks the one link in <main> with exactly this name.
  it("mainHasExactlyOneLinkWithTheHeroLoginName", () => {
    for (const [messages, locale] of [
      [hi, "hi"],
      [en, "en"],
    ] as const) {
      localStorage.setItem("hunarsetu.locale", locale);
      renderHome();

      const links = within(screen.getByRole("main")).getAllByRole("link", { name: messages.landing.login });
      expect(links).toHaveLength(1);
      expect(links[0].getAttribute("href")).toBe("/login/");
      cleanup();
    }
  });

  it("saysThePhotosAreIllustrative", () => {
    renderHome();
    expect(within(hero()).getByText(site.photos.caption)).toBeDefined();
    expect(screen.getAllByText(site.photos.caption).length).toBeGreaterThanOrEqual(2);
    expect(within(screen.getByRole("contentinfo")).getByText(site.footer.photosNote)).toBeDefined();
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

  // Roles, not steps: no heading is numbered, in either language's digits.
  it("showsTheThreeRolesWithoutNumbers", () => {
    renderHome();
    const titles = screen.getAllByRole("heading", { level: 3 }).map((h) => h.textContent);
    expect(titles).toEqual(
      expect.arrayContaining([hi.landing.roles.worker.title, hi.landing.roles.mentor.title, hi.landing.roles.customer.title]),
    );
    for (const heading of screen.getAllByRole("heading")) {
      expect(heading.textContent!.trim(), heading.textContent!).not.toMatch(/^[\d०-९]/);
    }
  });

  // The pilot build leaves NEXT_PUBLIC_PASSPORT_ENABLED unset: passports must not read as live.
  it("passportCopyIsFutureWhenPassportsAreOff", () => {
    const lead = () => within(hero()).getByText((_, el) => el?.tagName === "P" && el.textContent === hi.landing.lead);
    const trustTitle = (name: string) => screen.queryByRole("heading", { level: 2, name });

    renderHome();
    expect(within(hero()).getByText(hi.landing.passportsLater)).toBeDefined();
    expect(within(hero()).getByText(hi.landing.leadLater)).toBeDefined();
    expect(within(hero()).queryByText(hi.landing.lead)).toBeNull();
    expect(within(customerColumn()).getByText(hi.landing.roles.customer.bodyLater)).toBeDefined();
    expect(within(customerColumn()).queryByText(hi.landing.roles.customer.body)).toBeNull();
    expect(trustTitle(hi.landing.trust.titleLater)).not.toBeNull();
    expect(trustTitle(hi.landing.trust.title)).toBeNull();
    const trust = trustTitle(hi.landing.trust.titleLater)!.closest("section")!;
    expect(within(trust).getByText(hi.landing.trust.later)).toBeDefined();
    cleanup();

    vi.stubEnv("NEXT_PUBLIC_PASSPORT_ENABLED", "true");
    renderHome();
    expect(within(hero()).queryByText(hi.landing.passportsLater)).toBeNull();
    expect(lead()).toBeDefined();
    expect(within(hero()).queryByText(hi.landing.leadLater)).toBeNull();
    expect(within(customerColumn()).getByText(hi.landing.roles.customer.body)).toBeDefined();
    expect(trustTitle(hi.landing.trust.title)).not.toBeNull();
    expect(trustTitle(hi.landing.trust.titleLater)).toBeNull();
    expect(screen.queryByText(hi.landing.trust.later)).toBeNull();
  });

  // Matches passport.about.who: shown once, it can be passed on; it can be made not current.
  it("saysAShownPassportCanBePassedOnButMadeNotCurrent", () => {
    for (const messages of [hi, en]) {
      expect(messages.landing.trust.choice.body).toContain(messages === hi ? "आगे" : "pass it on");
      expect(messages.landing.trust.choice.body).toContain(messages === hi ? "अब मान्य नहीं" : "not current");
    }
  });
});

describe("homepage for someone signed in", () => {
  // The exported page is the homepage: first visitors and search engines get it at
  // once. Once the stored session turns out to be a signed-in user, they go home.
  it("showsTheHomepageWhileTheSessionIsBeingReadThenSendsASignedInUserHome", () => {
    state.session = undefined;
    const { rerender } = renderHome();
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(hi.landing.title);
    expect(screen.queryByRole("status")).toBeNull();
    expect(replace).not.toHaveBeenCalled();

    state.session = { userId: 1, role: "WORKER", name: "Asha", refreshToken: "r" };
    rerender(<Home />);
    expect(replace).toHaveBeenCalledWith("/worker/");
    expect(screen.queryByRole("heading", { level: 1 })).toBeNull();
  });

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

  it("sendsACustomerOnToTheCustomerScreensWhenTheMarketplaceIsOpen", () => {
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    state.session = { userId: 2, role: "CUSTOMER", name: "Meena", refreshToken: "r" };
    renderHome();
    expect(replace).toHaveBeenCalledWith("/customer/");
    expect(screen.queryByRole("heading", { level: 1 })).toBeNull();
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
