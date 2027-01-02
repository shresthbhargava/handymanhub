// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hiApp from "@/i18n/messages/hi.json";
import hi from "@/i18n/messages/customerHome/hi.json";
import HomePage from "./page";

const meena = vi.hoisted(() => ({ userId: 9, role: "CUSTOMER", name: "Meena", refreshToken: "r1", customerId: 41 }));
const state = vi.hoisted(() => ({ session: null as unknown, skills: null as unknown }));
const push = vi.hoisted(() => vi.fn());
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string): Promise<unknown> => {
      if (method === "GET" && path === "/api/v1/skills" && state.skills) return state.skills;
      throw new TypeError("Failed to fetch");
    }),
    logout: vi.fn(async () => {}),
  },
  session: { load: vi.fn(async () => state.session) },
  outbox: { list: vi.fn(async () => []) },
}));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => {
    void services.session.load();
    return state.session;
  },
  ROLE_HOME: { CUSTOMER: "/customer/home/" },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push, prefetch: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const skill = (id: number, name: string) => ({ id, name, category: "", description: null, tradeId: null });

async function open() {
  render(<HomePage />, { wrapper: I18nProvider });
  await act(async () => {});
}

const section = (title: string) => screen.getByRole("heading", { name: title }).closest("section")!;
const hrefOf = (name: RegExp | string) => screen.getByRole("link", { name }).getAttribute("href");

beforeEach(() => {
  state.session = meena;
  state.skills = [skill(1, "Electrician"), skill(3, "Plumber"), skill(5, "Mason"), skill(7, "Painter"), skill(8, "Carpenter")];
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
  Object.defineProperty(navigator, "onLine", { configurable: true, get: () => true });
});

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("the services home", () => {
  it("isHiddenWhenTheMarketplaceIsOff", async () => {
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "false");
    await open();
    expect(screen.getByText(hiApp.landing.roles.customer.afterPilot)).toBeDefined();
    expect(screen.queryByRole("heading", { name: hi.title })).toBeNull();
    expect(services.api.request).not.toHaveBeenCalled();
  });

  it("showsItsTitleAndTheWayToTheBookings", async () => {
    await open();
    expect(screen.getByRole("heading", { level: 1, name: hi.title })).toBeDefined();
    expect(hrefOf(hi.myBookings)).toBe("/customer/bookings/");
    expect(document.querySelector("[data-screen-word]")?.getAttribute("data-screen-word")).toBe("सेवा");
  });
});

describe("the trade grid", () => {
  it("linksEachTradeToTheFindScreenWithItsSkill", async () => {
    await open();
    const grid = section(hi.trades.title);
    const links = within(grid).getAllByRole("link");
    expect(links).toHaveLength(5);
    expect(within(grid).getByText("Electrician")).toBeDefined();
    expect(within(grid).getByText(hi.trades.electrician.line)).toBeDefined();
    expect(within(grid).getByRole("link", { name: new RegExp(hi.trades.electrician.name) }).getAttribute("href")).toBe(
      "/customer/?skill=1&trade=Electrician",
    );
    expect(within(grid).getByRole("link", { name: new RegExp(hi.trades.carpenter.name) }).getAttribute("href")).toBe(
      "/customer/?skill=8&trade=Carpenter",
    );
  });

  it("carriesTheTradeByNameWhenTheSkillsListCannotLoad", async () => {
    state.skills = null;
    await open();
    const grid = section(hi.trades.title);
    expect(within(grid).getByRole("link", { name: new RegExp(hi.trades.plumber.name) }).getAttribute("href")).toBe(
      "/customer/?trade=Plumber",
    );
  });

  it("addsThePincodeBeingTypedSoTheFindScreenSearchesAtOnce", async () => {
    await open();
    fireEvent.change(screen.getByLabelText(hi.search.label), { target: { value: "462001" } });
    const grid = section(hi.trades.title);
    expect(within(grid).getByRole("link", { name: new RegExp(hi.trades.mason.name) }).getAttribute("href")).toBe(
      "/customer/?skill=5&trade=Mason&pincode=462001",
    );
  });
});

describe("popular jobs", () => {
  it("linkToTheFindScreenWithTheirTradeChosen", async () => {
    await open();
    const jobs = section(hi.jobs.title);
    const links = within(jobs).getAllByRole("link");
    expect(links.length).toBeGreaterThanOrEqual(4);
    expect(links.length).toBeLessThanOrEqual(6);
    expect(within(jobs).getByRole("link", { name: new RegExp(hi.jobs.ceilingFan) }).getAttribute("href")).toBe(
      "/customer/?skill=1&trade=Electrician",
    );
    expect(within(jobs).getByRole("link", { name: new RegExp(hi.jobs.tap) }).getAttribute("href")).toBe(
      "/customer/?skill=3&trade=Plumber",
    );
  });
});

describe("search by area", () => {
  const typeAndSubmit = (value: string) => {
    fireEvent.change(screen.getByLabelText(hi.search.label), { target: { value } });
    fireEvent.click(screen.getByRole("button", { name: hi.search.submit }));
  };

  it("opensTheFindScreenWithAPincode", async () => {
    await open();
    typeAndSubmit(" 462001 ");
    expect(push).toHaveBeenCalledWith("/customer/?pincode=462001");
  });

  it("opensTheFindScreenWithAnArea", async () => {
    await open();
    typeAndSubmit("Arera Colony");
    expect(push).toHaveBeenCalledWith("/customer/?area=Arera+Colony");
  });

  it("saysWhatIsWrongAndStaysHere", async () => {
    await open();
    typeAndSubmit("4620");
    expect(screen.getByText(hi.search.pincodeDigits)).toBeDefined();
    expect(screen.getByLabelText(hi.search.label).getAttribute("aria-invalid")).toBe("true");
    typeAndSubmit("");
    expect(screen.getByText(hi.search.empty)).toBeDefined();
    expect(push).not.toHaveBeenCalled();
  });
});

describe("how it works and trust", () => {
  it("showsFourStepsInOrder", async () => {
    await open();
    const steps = within(section(hi.how.title)).getAllByRole("listitem");
    expect(steps.map((step) => step.textContent)).toEqual([
      expect.stringContaining(hi.how.choose),
      expect.stringContaining(hi.how.see),
      expect.stringContaining(hi.how.book),
      expect.stringContaining(hi.how.pay),
    ]);
  });

  // Honest only: no counts, percentages or testimonials.
  it("trustStripMakesNoNumberedClaims", async () => {
    await open();
    const strip = section(hi.trust.title);
    expect(within(strip).getAllByRole("listitem")).toHaveLength(3);
    expect(strip.textContent).not.toMatch(/[0-9\u0966-\u096F]/);
    expect(within(strip).queryByRole("blockquote")).toBeNull();
  });
});
