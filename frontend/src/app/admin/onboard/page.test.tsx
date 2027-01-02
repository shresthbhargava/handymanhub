// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import OnboardPage from "./page";

const ELECTRICIAN = { id: 2, code: "ELECTRICIAN", nameEn: "Electrician", nameHi: "बिजली मिस्त्री" };
const TILES = { id: 7, code: "TILE_FITTER", nameEn: "Tile fitter", nameHi: "टाइल मिस्त्री" };

const services = vi.hoisted(() => ({
  api: { request: vi.fn() },
  session: { load: vi.fn(async () => admin) },
}));
const admin = vi.hoisted(() => ({ userId: 1, role: "ADMIN", name: "Admin", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => admin,
  ROLE_HOME: { ADMIN: "/admin/" },
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }) }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("@/components/AppHeader", () => ({ AppHeader: () => null }));

/** The answer to POST /admin/trades; anything else is answered as the server would. */
let createTrade: (body: { code: string; nameEn: string; nameHi: string }) => unknown;

beforeEach(() => {
  createTrade = (body) => ({ id: 7, ...body });
  services.api.request.mockImplementation(async (method: string, path: string, body?: unknown) => {
    if (method === "GET" && path === "/api/v1/trades") return [ELECTRICIAN];
    if (method === "GET") return [];
    if (path === "/api/v1/admin/trades") return createTrade(body as { code: string; nameEn: string; nameHi: string });
    return { userId: 11 };
  });
});
afterEach(() => {
  cleanup();
  services.api.request.mockReset();
});

const a = hi.admin;
const posts = () => services.api.request.mock.calls.filter(([method]) => method === "POST");
const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

async function openMentorTab() {
  render(<OnboardPage />, { wrapper: I18nProvider });
  fireEvent.click(await screen.findByRole("tab", { name: a.tabs.mentor }));
  return screen.findByRole<HTMLSelectElement>("combobox", { name: a.trade });
}

async function startNewTrade() {
  const picker = await openMentorTab();
  fireEvent.change(picker, { target: { value: "new" } });
  return picker;
}

function fillMentor() {
  type(a.name, "रमेश कुमार");
  type(a.phone, "9876543210");
  type(a.pin, "123456");
  type(a.years, "12");
}

describe("a new trade while adding a mentor", () => {
  it("offersANewTradeInThePicker", async () => {
    const picker = await openMentorTab();
    expect(within(picker).getByRole("option", { name: a.newTradeOption })).toBeDefined();
    expect(screen.queryByLabelText(a.nameHi)).toBeNull();
  });

  it("makesTheCodeFromTheEnglishNameUntilItIsEdited", async () => {
    await startNewTrade();
    type(a.nameEn, "Tile fitter");
    const code = screen.getByLabelText<HTMLInputElement>(a.tradeCode);
    expect(code.value).toBe("TILE_FITTER");

    type(a.tradeCode, "tiles");
    expect(code.value).toBe("TILES");
    type(a.nameEn, "Tile and marble fitter");
    expect(code.value).toBe("TILES");
  });

  it("createsTheTradeChoosesItAndAddsThePerson", async () => {
    const picker = await startNewTrade();
    type(a.nameHi, "टाइल मिस्त्री");
    type(a.nameEn, "Tile fitter");
    fireEvent.click(screen.getByRole("button", { name: a.createTrade }));

    expect(await screen.findByText(a.added.replace("{name}", "टाइल मिस्त्री"))).toBeDefined();
    expect(picker.value).toBe("7");
    expect(screen.queryByLabelText(a.nameHi)).toBeNull();
    expect(posts()[0].slice(1, 3)).toEqual([
      "/api/v1/admin/trades",
      { code: "TILE_FITTER", nameEn: "Tile fitter", nameHi: "टाइल मिस्त्री" },
    ]);

    fillMentor();
    fireEvent.click(screen.getByRole("button", { name: a.createMentor }));

    expect(await screen.findByText(a.newTradeAdded)).toBeDefined();
    expect(posts()[1].slice(1, 3)).toEqual([
      "/api/v1/admin/mentors",
      { name: "रमेश कुमार", phone: "9876543210", pin: "123456", tradeId: 7, yearsExperience: 12 },
    ]);
    const link = screen.getByRole("link", { name: a.addTasksFor.replace("{name}", "टाइल मिस्त्री") });
    expect(link.getAttribute("href")).toBe("/admin/catalogue/?trade=TILE_FITTER");
  });

  it("choosesTheTradeThatIsAlreadyThere", async () => {
    createTrade = () => {
      throw new ApiError(409, { message: "Trade name already exists", existing: TILES });
    };
    const picker = await startNewTrade();
    type(a.nameHi, "टाइल  मिस्त्री ");
    type(a.nameEn, "tile fitter");
    fireEvent.click(screen.getByRole("button", { name: a.createTrade }));

    expect(await screen.findByText(a.tradeExists.replace("{name}", "टाइल मिस्त्री"))).toBeDefined();
    expect(picker.value).toBe("7");
    expect(within(picker).getByRole("option", { name: "टाइल मिस्त्री" })).toBeDefined();

    fillMentor();
    fireEvent.click(screen.getByRole("button", { name: a.createMentor }));
    expect(await screen.findByText(a.created.replace("{name}", "रमेश कुमार"))).toBeDefined();
    // It was not made here, so there is nothing new to add tasks to.
    expect(screen.queryByText(a.newTradeAdded)).toBeNull();
  });

  it("checksTheNamesBeforeSending", async () => {
    await startNewTrade();
    type(a.nameHi, "Tiles");
    type(a.nameEn, "टाइल");
    fireEvent.click(screen.getByRole("button", { name: a.createTrade }));

    expect(screen.getByText(a.problems.nameHi)).toBeDefined();
    expect(screen.getByText(a.problems.nameEn)).toBeDefined();
    expect(posts()).toEqual([]);
  });

  it("doesNotAddTheMentorUntilTheTradeIsMade", async () => {
    await startNewTrade();
    fillMentor();
    fireEvent.click(screen.getByRole("button", { name: a.createMentor }));

    expect(screen.getByText(a.problems.tradeId)).toBeDefined();
    expect(posts()).toEqual([]);
  });
});
