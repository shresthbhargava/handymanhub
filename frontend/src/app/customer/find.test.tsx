// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import m from "@/i18n/messages/search/hi.json";
import { ApiError } from "@/lib/api/errors";
import { fill, type WorkerCardData, type WorkerPage } from "@/lib/workerSearch";
import FindPage from "./page";

type Answer = (body: unknown) => unknown;
const answers = vi.hoisted(() => new Map<string, Answer>());
const meena = vi.hoisted(() => ({ userId: 9, role: "CUSTOMER", name: "Meena", refreshToken: "r1", customerId: 41 }));
const state = vi.hoisted(() => ({ params: new URLSearchParams(), session: null as unknown }));
const replace = vi.hoisted(() => vi.fn());
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      const answer = answers.get(`${method} ${path}`);
      if (!answer) throw new TypeError("Failed to fetch");
      return answer(body);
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
  ROLE_HOME: { CUSTOMER: "/customer/" },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => state.params,
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const SKILLS = [
  { id: 3, name: "Electrician", category: "Electrical", description: null, tradeId: 1 },
  { id: 4, name: "Plumber", category: "Plumbing", description: null, tradeId: null },
];

const card = (workerId: number, workerName: string, more: Partial<WorkerCardData> = {}): WorkerCardData => ({
  workerId,
  workerName,
  skillId: 3,
  skillName: "Electrician",
  skillCategory: "Electrical",
  pincode: "462001",
  experienceYears: 6,
  dailyRate: 650,
  averageRating: null,
  totalReviews: 0,
  mentorVerified: false,
  mentorCheckedJobs: null,
  ...more,
});

const page = (content: WorkerCardData[], more: Partial<WorkerPage> = {}): WorkerPage => ({
  content,
  pageNumber: 0,
  totalElements: content.length,
  last: true,
  ...more,
});

const finds = () =>
  services.api.request.mock.calls
    .map(([, path]) => String(path))
    .filter((path) => path.startsWith("/api/v1/workers/find"));

function open(params = "") {
  state.params = new URLSearchParams(params);
  return render(<FindPage />, { wrapper: I18nProvider });
}

const cardOf = async (name: string) => within((await screen.findByRole("heading", { name })).closest("li")!);

beforeEach(() => {
  answers.clear();
  state.session = meena;
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
  Object.defineProperty(navigator, "onLine", { configurable: true, get: () => true });
  answers.set("GET /api/v1/skills", () => SKILLS);
});

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("the address", () => {
  it("searchesForTheSkillAndPincodeItWasOpenedWith", async () => {
    answers.set("GET /api/v1/workers/find?skillId=3&pincode=462001&sort=BEST_RATED", () => page([card(5, "Ravi")]));
    open("skill=3&pincode=462001");

    expect(await screen.findByRole("heading", { name: "Ravi" })).toBeDefined();
    expect(screen.getByRole("heading", { level: 2 }).textContent).toBe(
      fill(m.results.heading, { trade: "Electrician", where: fill(m.results.pincode, { pincode: "462001" }) }),
    );
    expect((screen.getByLabelText(m.form.trade) as HTMLSelectElement).value).toBe("3");
    expect((screen.getByLabelText(m.form.where) as HTMLInputElement).value).toBe("462001");
  });

  it("findsTheTradeByNameAndSearchesAnArea", async () => {
    answers.set("GET /api/v1/workers/find?skillId=4&area=Arera+Colony&sort=BEST_RATED", () =>
      page([card(7, "Sita", { skillId: 4, skillName: "Plumber" })]),
    );
    open("trade=Plumber&area=Arera Colony");

    expect(await screen.findByRole("heading", { name: "Sita" })).toBeDefined();
    expect(screen.getByRole("heading", { level: 2 }).textContent).toBe(
      fill(m.results.heading, { trade: "Plumber", where: "Arera Colony" }),
    );
  });

  it("saysSoWhenTheTradeIsNotOnTheList", async () => {
    open("trade=Tiler&pincode=462001");

    expect(await screen.findByText(fill(m.results.unknownTrade, { trade: "Tiler" }))).toBeDefined();
    expect(finds()).toEqual([]);
  });

  it("opensWithNoSearchWhenTheAddressHasNone", async () => {
    open();
    await screen.findByRole("option", { name: "Electrician" });
    expect(finds()).toEqual([]);
  });

  it("readsTheFiltersBackFromTheAddress", async () => {
    answers.set(
      "GET /api/v1/workers/find?skillId=3&pincode=462001&minRate=300&maxRate=900&minRating=4&verifiedOnly=true&sort=PRICE_LOW",
      () => page([]),
    );
    open("skill=3&pincode=462001&minRate=300&maxRate=900&minRating=4&verified=1&sort=PRICE_LOW");

    expect(await screen.findByText(m.results.none)).toBeDefined();
    expect((screen.getByLabelText(m.form.minRate) as HTMLInputElement).value).toBe("300");
    expect((screen.getByLabelText(m.form.sort) as HTMLSelectElement).value).toBe("PRICE_LOW");
    expect((screen.getByLabelText(m.form.verifiedOnly) as HTMLInputElement).checked).toBe(true);
  });
});

describe("the filters", () => {
  it("sendsEveryFilterToTheServerAndKeepsThemInTheAddress", async () => {
    const query = "skillId=3&area=462&minRate=300&maxRate=900&minRating=3&verifiedOnly=true&sort=MOST_VERIFIED";
    answers.set(`GET /api/v1/workers/find?${query}`, () => page([card(5, "Ravi")]));
    open();
    await screen.findByRole("option", { name: "Electrician" });

    fireEvent.change(screen.getByLabelText(m.form.trade), { target: { value: "3" } });
    fireEvent.change(screen.getByLabelText(m.form.where), { target: { value: "462" } });
    fireEvent.change(screen.getByLabelText(m.form.sort), { target: { value: "MOST_VERIFIED" } });
    fireEvent.change(screen.getByLabelText(m.form.minRating), { target: { value: "3" } });
    fireEvent.change(screen.getByLabelText(m.form.minRate), { target: { value: "300" } });
    fireEvent.change(screen.getByLabelText(m.form.maxRate), { target: { value: "900" } });
    fireEvent.click(screen.getByLabelText(m.form.verifiedOnly));
    fireEvent.click(screen.getByRole("button", { name: m.form.search }));

    expect(await screen.findByRole("heading", { name: "Ravi" })).toBeDefined();
    expect(finds()).toEqual([`/api/v1/workers/find?${query}`]);
    expect(replace).toHaveBeenCalledWith(
      "/customer/?skill=3&area=462&minRate=300&maxRate=900&minRating=3&verified=1&sort=MOST_VERIFIED",
    );
  });

  it("checksThePlaceAndTheRatesBeforeAskingTheServer", async () => {
    open();
    await screen.findByRole("option", { name: "Electrician" });

    fireEvent.change(screen.getByLabelText(m.form.where), { target: { value: "46" } });
    fireEvent.change(screen.getByLabelText(m.form.minRate), { target: { value: "900" } });
    fireEvent.change(screen.getByLabelText(m.form.maxRate), { target: { value: "300" } });
    fireEvent.click(screen.getByRole("button", { name: m.form.search }));
    expect(screen.getByText(m.form.pincodeDigits)).toBeDefined();
    expect(screen.getByText(m.form.rateOrder)).toBeDefined();

    fireEvent.change(screen.getByLabelText(m.form.minRate), { target: { value: "25000" } });
    fireEvent.click(screen.getByRole("button", { name: m.form.search }));
    expect(screen.getByText(m.form.rateInvalid)).toBeDefined();
    expect(finds()).toEqual([]);
  });

  it("searchesEveryTradeEverywhereWithNothingChosen", async () => {
    answers.set("GET /api/v1/workers/find?sort=BEST_RATED", () => page([card(5, "Ravi")]));
    open();
    await screen.findByRole("option", { name: "Electrician" });
    fireEvent.click(screen.getByRole("button", { name: m.form.search }));

    expect(await screen.findByRole("heading", { name: "Ravi" })).toBeDefined();
    expect(screen.getByRole("heading", { level: 2 }).textContent).toBe(
      fill(m.results.heading, { trade: m.form.allTrades, where: m.results.anywhere }),
    );
  });
});

describe("a worker card", () => {
  it("showsTheRateOrThatItIsNotSet", async () => {
    answers.set("GET /api/v1/workers/find?skillId=3&pincode=462001&sort=BEST_RATED", () =>
      page([card(5, "Ravi Kumar", { dailyRate: 1200 }), card(6, "Sita Bai", { dailyRate: null })]),
    );
    open("skill=3&pincode=462001");

    const ravi = await cardOf("Ravi Kumar");
    const sita = await cardOf("Sita Bai");
    expect(ravi.getByText(fill(m.card.dailyRate, { rate: "₹1,200" }))).toBeDefined();
    expect(sita.getByText(m.card.noRate)).toBeDefined();
    expect(ravi.getByText("RK")).toBeDefined();
    expect(ravi.getByText(fill(m.card.area, { pincode: "462001" }))).toBeDefined();
    expect(ravi.getByRole("link", { name: fill(m.card.see, { name: "Ravi Kumar" }) }).getAttribute("href")).toBe(
      "/customer/worker/?id=5&skill=3&pincode=462001",
    );
    expect(sita.getByRole("link", { name: fill(m.card.book, { name: "Sita Bai" }) }).getAttribute("href")).toBe(
      "/customer/book/?worker=6&skill=3",
    );
  });

  it("showsTheCustomerRatingAndTheMentorsCheckApart", async () => {
    answers.set("GET /api/v1/workers/find?skillId=3&pincode=462001&sort=BEST_RATED", () =>
      page([
        card(5, "Ravi", { averageRating: 4.3, totalReviews: 12, mentorVerified: true, mentorCheckedJobs: 3 }),
        card(6, "Sita", { averageRating: 5, totalReviews: 1 }),
        card(7, "Gita", { mentorVerified: true, mentorCheckedJobs: 1 }),
        card(8, "Mohan"),
      ]),
    );
    open("skill=3&pincode=462001");

    const ravi = await cardOf("Ravi");
    expect(ravi.getByText(m.card.verified)).toBeDefined();
    expect(ravi.getByText(fill(m.card.checkedJobs, { count: 3 }))).toBeDefined();
    expect(ravi.getByText(fill(m.card.rating, { rating: "4.3" }))).toBeDefined();
    expect(ravi.getByText(fill(m.card.reviews, { count: 12 }))).toBeDefined();
    // Two labelled rows, never one number.
    expect(ravi.getByText(m.card.mentor).closest("div")).not.toBe(ravi.getByText(m.card.customers).closest("div"));

    const sita = await cardOf("Sita");
    expect(sita.queryByText(m.card.verified)).toBeNull();
    expect(sita.queryByText(m.card.mentor)).toBeNull();
    expect(sita.getByText(fill(m.card.reviewsOne, { count: 1 }))).toBeDefined();

    const gita = await cardOf("Gita");
    expect(gita.getByText(m.card.verified)).toBeDefined();
    expect(gita.getByText(fill(m.card.checkedJobsOne, { count: 1 }))).toBeDefined();
    expect(gita.getByText(m.card.noRatings)).toBeDefined();

    const mohan = await cardOf("Mohan");
    expect(mohan.queryByText(m.card.verified)).toBeNull();
    expect(mohan.getByText(m.card.noRatings)).toBeDefined();
  });
});

describe("pages and empty states", () => {
  it("showsTwentyAtATimeAndMoreOnRequest", async () => {
    const first = Array.from({ length: 20 }, (_, i) => card(100 + i, `Worker ${i}`));
    answers.set("GET /api/v1/workers/find?pincode=462001&sort=BEST_RATED", () =>
      page(first, { totalElements: 21, last: false }),
    );
    answers.set("GET /api/v1/workers/find?pincode=462001&sort=BEST_RATED&page=1", () =>
      page([card(200, "Last One")], { pageNumber: 1, totalElements: 21, last: true }),
    );
    open("pincode=462001");

    expect(await screen.findByText(fill(m.results.count, { count: 21 }))).toBeDefined();
    expect(screen.getAllByRole("heading", { level: 3 })).toHaveLength(20);
    fireEvent.click(screen.getByRole("button", { name: m.results.more }));

    expect(await screen.findByRole("heading", { name: "Last One" })).toBeDefined();
    expect(screen.getAllByRole("heading", { level: 3 })).toHaveLength(21);
    expect(screen.queryByRole("button", { name: m.results.more })).toBeNull();
  });

  it("suggestsNearbyPincodesAndRemovingFiltersWhenNobodyIsFound", async () => {
    answers.set("GET /api/v1/workers/find?skillId=3&pincode=462001&minRating=4&sort=BEST_RATED", () => page([]));
    answers.set("GET /api/v1/workers/find?skillId=3&area=462&minRating=4&sort=BEST_RATED", () => page([]));
    answers.set("GET /api/v1/workers/find?skillId=3&area=462&sort=BEST_RATED", () => page([card(5, "Ravi")]));
    open("skill=3&pincode=462001&minRating=4");

    expect(await screen.findByText(m.results.none)).toBeDefined();
    expect(screen.getByText(m.results.noneTry)).toBeDefined();
    fireEvent.click(screen.getByRole("button", { name: m.results.wider }));
    expect(await screen.findByText(fill(m.results.prefix, { prefix: "462" }), { exact: false })).toBeDefined();
    await screen.findByText(m.results.none);
    // The nearest it widens to is the first three digits: then only the filters are left to remove.
    expect(screen.queryByRole("button", { name: m.results.wider })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: m.results.clearFilters }));

    expect(await screen.findByRole("heading", { name: "Ravi" })).toBeDefined();
  });

  it("saysWhenTheSearchFailsOrThereIsNoConnection", async () => {
    answers.set("GET /api/v1/workers/find?skillId=3&pincode=462001&sort=BEST_RATED", () => {
      throw new ApiError(500, null);
    });
    open("skill=3&pincode=462001");
    expect(await screen.findByText(m.results.failed)).toBeDefined();
    cleanup();

    Object.defineProperty(navigator, "onLine", { configurable: true, get: () => false });
    open();
    expect(await screen.findByText(hi.results.offline)).toBeDefined();
  });

  it("showsCardShapesWhileSearching", async () => {
    let answer: (value: WorkerPage) => void = () => {};
    answers.set(
      "GET /api/v1/workers/find?skillId=3&pincode=462001&sort=BEST_RATED",
      () => new Promise<WorkerPage>((resolve) => (answer = resolve)),
    );
    open("skill=3&pincode=462001");

    expect(await screen.findByTestId("search-skeleton")).toBeDefined();
    expect(screen.getByText(m.results.searching)).toBeDefined();
    await act(async () => answer(page([card(5, "Ravi")])));
    expect(screen.queryByTestId("search-skeleton")).toBeNull();
    expect(screen.getByRole("heading", { name: "Ravi" })).toBeDefined();
  });
});
