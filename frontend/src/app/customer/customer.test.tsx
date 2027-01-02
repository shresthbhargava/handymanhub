// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { CustomerBooking, WorkerMatch } from "@/lib/api/customer";
import { ApiError } from "@/lib/api/errors";
import BookPage from "./book/page";
import BookingsPage from "./bookings/page";
import FindPage from "./page";
import WorkerPage from "./worker/page";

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

const t = hi.customer;
const fill = (template: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, String(value)), template);

const match = (workerId: number, workerName: string, more: Partial<WorkerMatch> = {}): WorkerMatch => ({
  id: workerId * 10,
  workerId,
  workerName,
  workerPincode: "462001",
  skillId: 3,
  skillName: "Electrician",
  skillCategory: "Electrical",
  experienceYears: 6,
  workerAvailable: true,
  ...more,
});

const booking = (
  id: number,
  status: CustomerBooking["status"],
  more: Partial<CustomerBooking> = {},
): CustomerBooking => ({
  id,
  customerId: 41,
  customerName: "Meena",
  workerId: id + 100,
  workerName: `Worker ${id}`,
  contractorId: null,
  contractorName: null,
  skillId: 3,
  skillName: "Electrician",
  scheduledDate: "2027-01-20",
  durationDays: 2,
  status,
  address: "7 Arera Colony",
  notes: null,
  createdAt: "2027-01-10T10:00:00",
  ...more,
});

const requests = () => services.api.request.mock.calls.map(([method, path, body]) => [method, path, body]);
const sent = (method: string) => requests().filter(([m]) => m === method);

function open(page: ReactNode, params = "") {
  state.params = new URLSearchParams(params);
  return render(page, { wrapper: I18nProvider });
}

beforeEach(() => {
  answers.clear();
  state.session = meena;
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-14T19:30:00Z") });
  Object.defineProperty(navigator, "onLine", { configurable: true, get: () => true });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("the marketplace flag", () => {
  // Review Focus 3: on the pilot, no customer route calls the API.
  it("customerScreensAreHiddenWhenTheMarketplaceIsOff", async () => {
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "false");
    for (const [page, params] of [
      [<FindPage key="find" />, "skill=3&pincode=462001"],
      [<WorkerPage key="worker" />, "id=5"],
      [<BookPage key="book" />, "worker=5&skill=3"],
      [<BookingsPage key="bookings" />, ""],
    ] as const) {
      open(page, params);
      await act(async () => {});
      expect(screen.getByText(hi.landing.roles.customer.afterPilot)).toBeDefined();
      expect(screen.queryByRole("button", { name: t.find.search })).toBeNull();
      cleanup();
    }
    expect(services.api.request).not.toHaveBeenCalled();
    expect(services.session.load).not.toHaveBeenCalled();
    expect(replace).not.toHaveBeenCalled();
  });
});

describe("find a worker", () => {
  it("searchListsWorkersForTradeAndPincode", async () => {
    answers.set("GET /api/v1/skills", () => [
      { id: 3, name: "Electrician", category: "Electrical", description: null, tradeId: null },
      { id: 4, name: "Plumber", category: "Plumbing", description: null, tradeId: null },
    ]);
    answers.set("GET /api/v1/workers/search?skillId=3&pincode=462001", () => [
      match(5, "Ravi Kumar"),
      match(6, "Sita Bai", { experienceYears: null }),
    ]);
    answers.set("GET /api/v1/workers/5/rating", () => ({ averageRating: 4.3, totalReviews: 12 }));
    answers.set("GET /api/v1/workers/6/rating", () => ({ averageRating: 0, totalReviews: 0 }));
    open(<FindPage />);

    const trade = (await screen.findByLabelText(t.find.trade)) as HTMLSelectElement;
    await screen.findByRole("option", { name: "Electrician" });
    fireEvent.click(screen.getByRole("button", { name: t.find.search }));
    expect(screen.getByText(t.find.tradeRequired)).toBeDefined();
    fireEvent.change(trade, { target: { value: "3" } });
    fireEvent.change(screen.getByLabelText(t.find.pincode), { target: { value: "4620" } });
    fireEvent.click(screen.getByRole("button", { name: t.find.search }));
    expect(screen.getByText(t.find.pincodeInvalid)).toBeDefined();
    expect(requests().filter(([, path]) => String(path).includes("search"))).toEqual([]);

    fireEvent.change(screen.getByLabelText(t.find.pincode), { target: { value: "462001" } });
    fireEvent.click(screen.getByRole("button", { name: t.find.search }));

    const ravi = within((await screen.findByRole("heading", { name: "Ravi Kumar" })).closest("li")!);
    const sita = within(screen.getByRole("heading", { name: "Sita Bai" }).closest("li")!);
    // A worker is a card: name, trade, rating and pincode area, and two actions named for them.
    expect(ravi.getByText("Electrician")).toBeDefined();
    expect(await ravi.findByText(fill(t.worker.rating, { rating: "4.3" }))).toBeDefined();
    expect(ravi.getByText(fill(t.worker.area, { pincode: "462001" }))).toBeDefined();
    expect(ravi.getByRole("link", { name: fill(t.worker.book, { name: "Ravi Kumar" }) }).getAttribute("href")).toBe(
      "/customer/book/?worker=5&skill=3",
    );
    expect(ravi.getByRole("link", { name: fill(t.worker.see, { name: "Ravi Kumar" }) }).getAttribute("href")).toBe(
      "/customer/worker/?id=5&skill=3&pincode=462001",
    );
    expect(await sita.findByText(t.worker.noReviews)).toBeDefined();
    expect(sent("GET").map(([, path]) => path)).toContain("/api/v1/workers/search?skillId=3&pincode=462001");
    // The search is kept in the address, so the way back from a profile finds it again.
    expect(replace).toHaveBeenCalledWith("/customer/?skill=3&pincode=462001");
  });

  it("eachCardShowsTheWorkersDailyRateOrThatItIsNotSet", async () => {
    answers.set("GET /api/v1/skills", () => [
      { id: 3, name: "Electrician", category: "Electrical", description: null, tradeId: null },
    ]);
    answers.set("GET /api/v1/workers/search?skillId=3&pincode=462001", () => [
      match(5, "Ravi Kumar", { workerDailyRate: 1200 }),
      match(6, "Sita Bai", { workerDailyRate: null }),
    ]);
    open(<FindPage />, "skill=3&pincode=462001");

    const ravi = within((await screen.findByRole("heading", { name: "Ravi Kumar" })).closest("li")!);
    const sita = within(screen.getByRole("heading", { name: "Sita Bai" }).closest("li")!);
    expect(ravi.getByText(fill(t.worker.dailyRate, { rate: "₹1,200" }))).toBeDefined();
    expect(sita.getByText(t.worker.noRate)).toBeDefined();
    // Booking still works without a rate.
    expect(sita.getByRole("link", { name: fill(t.worker.book, { name: "Sita Bai" }) })).toBeDefined();
  });

  it("searchesAgainFromTheAddressAndSaysWhenNobodyIsThere", async () => {
    answers.set("GET /api/v1/skills", () => [
      { id: 3, name: "Electrician", category: "E", description: null, tradeId: null },
    ]);
    answers.set("GET /api/v1/workers/search?skillId=3&pincode=462001", () => []);
    open(<FindPage />, "skill=3&pincode=462001");
    expect(await screen.findByText(fill(t.find.none, { pincode: "462001" }))).toBeDefined();
  });

  it("showsTheOfflineNoteWithNoConnection", async () => {
    Object.defineProperty(navigator, "onLine", { configurable: true, get: () => false });
    open(<FindPage />);
    expect(await screen.findByText(hi.results.offline)).toBeDefined();
  });
});

describe("a worker's profile", () => {
  it("showsTheRatingTheReviewsAndABookButtonNamedForThem", async () => {
    answers.set("GET /api/v1/workers/5", () => ({
      id: 5,
      name: "Ravi Kumar",
      phone: "9876543210",
      pincode: "462001",
      dailyRate: 650,
      available: true,
      contractorId: null,
      contractorName: null,
      createdAt: "2026-12-01T10:00:00",
    }));
    answers.set("GET /api/v1/workers/5/rating", () => ({ averageRating: 4.5, totalReviews: 2 }));
    answers.set("GET /api/v1/workers/5/skills", () => [match(5, "Ravi Kumar")]);
    answers.set("GET /api/v1/reviews/worker/5?size=50", () => ({
      content: [
        {
          id: 1,
          bookingId: 11,
          rating: 5,
          comment: "Neat wiring",
          createdAt: "2027-01-02T10:00:00",
          customerName: "A",
        },
        { id: 2, bookingId: 12, rating: 4, comment: null, createdAt: "2027-01-03T10:00:00", customerName: "B" },
      ],
    }));
    open(<WorkerPage />, "id=5&skill=3&pincode=462001");

    expect(await screen.findByRole("heading", { level: 1, name: "Ravi Kumar" })).toBeDefined();
    expect(await screen.findByText(fill(t.worker.rating, { rating: "4.5" }))).toBeDefined();
    expect(screen.getByText("Neat wiring")).toBeDefined();
    expect(screen.getByRole("link", { name: fill(t.worker.book, { name: "Ravi Kumar" }) }).getAttribute("href")).toBe(
      "/customer/book/?worker=5&skill=3",
    );
    expect(screen.getByRole("link", { name: t.worker.back }).getAttribute("href")).toBe(
      "/customer/?skill=3&pincode=462001",
    );
    // The phone number is not shown: contact goes through the booking.
    expect(screen.queryByText("9876543210")).toBeNull();
    expect(screen.getByText(fill(t.worker.dailyRate, { rate: "₹650" }))).toBeDefined();
  });

  it("saysWhenTheWorkersRateIsNotSet", async () => {
    answers.set("GET /api/v1/workers/5", () => ({ id: 5, name: "Ravi Kumar", pincode: null, available: true }));
    answers.set("GET /api/v1/workers/5/skills", () => [match(5, "Ravi Kumar")]);
    open(<WorkerPage />, "id=5");

    expect(await screen.findByRole("heading", { level: 1, name: "Ravi Kumar" })).toBeDefined();
    expect(screen.getByText(t.worker.noRate)).toBeDefined();
    expect(screen.getByRole("link", { name: fill(t.worker.book, { name: "Ravi Kumar" }) })).toBeDefined();
  });

  it("saysSoWhenTheWorkerIsNotListed", async () => {
    answers.set("GET /api/v1/workers/5", () => {
      throw new ApiError(404, null);
    });
    open(<WorkerPage />, "id=5");
    expect(await screen.findByText(t.worker.gone)).toBeDefined();
  });
});

describe("booking", () => {
  function listWorker(dailyRate: number | null = null) {
    answers.set("GET /api/v1/workers/5", () => ({
      id: 5,
      name: "Ravi Kumar",
      pincode: "462001",
      available: true,
      dailyRate,
    }));
    answers.set("GET /api/v1/workers/5/skills", () => [
      match(5, "Ravi Kumar"),
      match(5, "Ravi Kumar", { skillId: 4, skillName: "Plumber" }),
    ]);
  }
  const field = (label: string) => screen.getByLabelText(label) as HTMLInputElement;
  const submit = () => screen.getByRole("button", { name: fill(t.book.submit, { name: "Ravi Kumar" }) });

  async function fillTheForm() {
    open(<BookPage />, "worker=5&skill=4");
    await screen.findByRole("heading", { level: 1, name: fill(t.book.title, { name: "Ravi Kumar" }) });
    expect((field(t.book.trade) as unknown as HTMLSelectElement).value).toBe("4");
    fireEvent.change(field(t.book.date), { target: { value: "2027-01-20" } });
    fireEvent.change(field(t.book.days), { target: { value: "3" } });
    fireEvent.change(field(t.book.address), { target: { value: "7 Arera Colony" } });
    fireEvent.change(field(t.book.notes), { target: { value: "Two sockets" } });
  }

  const expectTheFormKept = () => {
    expect(field(t.book.date).value).toBe("2027-01-20");
    expect(field(t.book.days).value).toBe("3");
    expect(field(t.book.address).value).toBe("7 Arera Colony");
    expect(field(t.book.notes).value).toBe("Two sockets");
    expect((field(t.book.trade) as unknown as HTMLSelectElement).value).toBe("4");
    expect((submit() as HTMLButtonElement).disabled).toBe(false);
  };

  // Review Focus 4.
  it("aRefusedBookingKeepsTheFormAndSaysWhy", async () => {
    listWorker();
    await fillTheForm();

    const refusals: [unknown, string][] = [
      [new ApiError(404, { message: "Worker not found" }), t.book.error.gone],
      [new ApiError(409, { message: "already booked" }), fill(t.book.error.taken, { name: "Ravi Kumar" })],
      [new TypeError("Failed to fetch"), t.book.error.offline],
      [new ApiError(500, null), t.book.error.failed],
    ];
    for (const [refusal, message] of refusals) {
      answers.set("POST /api/v1/bookings", () => {
        throw refusal;
      });
      await act(async () => {
        fireEvent.click(submit());
      });
      expect((await screen.findByRole("alert")).textContent).toBe(message);
      expectTheFormKept();
    }

    expect(sent("POST").at(-1)).toEqual([
      "POST",
      "/api/v1/bookings",
      {
        customerId: 41,
        workerId: 5,
        skillId: 4,
        scheduledDate: "2027-01-20",
        durationDays: 3,
        address: "7 Arera Colony",
        notes: "Two sockets",
      },
    ]);
    // Each message is its own.
    expect(new Set(refusals.map(([, message]) => message)).size).toBe(refusals.length);
  });

  it("estimatesTheRateTimesTheDaysPaidInCash", async () => {
    listWorker(700);
    await fillTheForm();

    expect(screen.getByText(fill(t.book.estimate, { total: "₹2,100" }))).toBeDefined();
    expect(screen.getByText(`₹700 रोज़ × 3 दिन`)).toBeDefined();
    expect(screen.getByText(t.book.cash)).toBeDefined();
    fireEvent.change(field(t.book.days), { target: { value: "1" } });
    expect(screen.getByText(fill(t.book.estimate, { total: "₹700" }))).toBeDefined();
    // No estimate for a number of days the server would refuse.
    fireEvent.change(field(t.book.days), { target: { value: "0" } });
    expect(screen.queryByText(/अनुमानित कुल/)).toBeNull();
  });

  it("booksAWorkerWithNoRateWithNoEstimate", async () => {
    listWorker(null);
    answers.set("POST /api/v1/bookings", () => booking(12, "PENDING"));
    await fillTheForm();

    expect(screen.getByText(t.book.noEstimate)).toBeDefined();
    expect(screen.getByText(t.book.cash)).toBeDefined();
    expect(screen.queryByText(/अनुमानित कुल/)).toBeNull();
    await act(async () => {
      fireEvent.click(submit());
    });
    expect(await screen.findByText(fill(t.book.done, { name: "Ravi Kumar" }))).toBeDefined();
    // Never a price: the server quotes it.
    expect(Object.keys(sent("POST")[0][2] as object)).not.toContain("quotedTotal");
  });

  it("checksTheDateAndDaysBeforeAskingTheServer", async () => {
    listWorker();
    await fillTheForm();
    fireEvent.change(field(t.book.date), { target: { value: "2027-01-14" } });
    fireEvent.click(submit());
    // Yesterday in India, where the server reads the date.
    expect(screen.getByText(t.book.dateRequired)).toBeDefined();
    fireEvent.change(field(t.book.date), { target: { value: "2027-01-15" } });
    fireEvent.change(field(t.book.days), { target: { value: "0" } });
    fireEvent.click(submit());
    expect(screen.getByText(t.book.daysInvalid)).toBeDefined();
    expect(sent("POST")).toEqual([]);
  });

  it("aBookingThatGoesThroughSaysSoAndLeadsToMyBookings", async () => {
    listWorker();
    answers.set("POST /api/v1/bookings", () => booking(12, "PENDING"));
    await fillTheForm();
    await act(async () => {
      fireEvent.click(submit());
    });
    expect(await screen.findByText(fill(t.book.done, { name: "Ravi Kumar" }))).toBeDefined();
    expect(screen.getByRole("link", { name: t.book.seeBookings }).getAttribute("href")).toBe("/customer/bookings/");
  });
});

describe("my bookings", () => {
  const row = (id: number) => within(screen.getByText(`Worker ${id}`).closest("li") as HTMLElement);

  it("cancelAsksForConfirmation", async () => {
    let status: CustomerBooking["status"] = "CONFIRMED";
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [booking(1, "PENDING"), booking(2, status), booking(3, "IN_PROGRESS"), booking(4, "CANCELLED")],
    }));
    answers.set("PATCH /api/v1/bookings/2/cancel", () => booking(2, (status = "CANCELLED")));
    open(<BookingsPage />);
    await screen.findByText("Worker 2");

    // Only bookings not yet under way can be cancelled.
    expect(row(1).getByRole("button", { name: t.bookings.cancel })).toBeDefined();
    expect(row(3).queryByRole("button", { name: t.bookings.cancel })).toBeNull();
    expect(row(4).queryByRole("button", { name: t.bookings.cancel })).toBeNull();

    fireEvent.click(row(2).getByRole("button", { name: t.bookings.cancel }));
    expect(row(2).getByText(fill(t.bookings.confirmCancel, { name: "Worker 2" }))).toBeDefined();
    fireEvent.click(row(2).getByRole("button", { name: t.bookings.keep }));
    expect(sent("PATCH")).toEqual([]);

    fireEvent.click(row(2).getByRole("button", { name: t.bookings.cancel }));
    await act(async () => {
      fireEvent.click(row(2).getByRole("button", { name: t.bookings.yesCancel }));
    });
    expect(sent("PATCH")).toEqual([["PATCH", "/api/v1/bookings/2/cancel", undefined]]);
    await waitFor(() => expect(row(2).getByText(t.bookings.status.CANCELLED)).toBeDefined());
    expect(row(2).queryByRole("button", { name: t.bookings.cancel })).toBeNull();
  });

  it("aCancelTheServerRefusesSaysWhy", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({ content: [booking(2, "CONFIRMED")] }));
    answers.set("PATCH /api/v1/bookings/2/cancel", () => {
      throw new ApiError(409, null);
    });
    open(<BookingsPage />);
    await screen.findByText("Worker 2");
    fireEvent.click(row(2).getByRole("button", { name: t.bookings.cancel }));
    await act(async () => {
      fireEvent.click(row(2).getByRole("button", { name: t.bookings.yesCancel }));
    });
    expect((await screen.findByRole("alert")).textContent).toBe(t.bookings.error.changed);
  });

  it("reviewOnlyAfterCompleted", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [
        booking(1, "PENDING"),
        booking(2, "CONFIRMED"),
        booking(3, "IN_PROGRESS"),
        booking(4, "COMPLETED"),
        booking(5, "CANCELLED"),
        booking(6, "COMPLETED"),
      ],
    }));
    answers.set("GET /api/v1/reviews/worker/104?size=50", () => ({ content: [] }));
    // Booking 6 already has its review.
    answers.set("GET /api/v1/reviews/worker/106?size=50", () => ({ content: [{ id: 1, bookingId: 6, rating: 4 }] }));
    answers.set("POST /api/v1/reviews", () => ({ id: 2, bookingId: 4, rating: 5 }));
    open(<BookingsPage />);
    await screen.findByText("Worker 4");

    const rate = (id: number) => fill(t.bookings.review, { name: `Worker ${id}` });
    for (const id of [1, 2, 3, 5]) expect(row(id).queryByRole("button", { name: rate(id) })).toBeNull();
    expect(await row(6).findByText(fill(t.bookings.reviewed, { rating: 4 }))).toBeDefined();
    expect(row(6).queryByRole("button", { name: rate(6) })).toBeNull();

    fireEvent.click(row(4).getByRole("button", { name: rate(4) }));
    fireEvent.click(row(4).getByRole("button", { name: t.bookings.sendReview }));
    expect(row(4).getByText(t.bookings.reviewNeedsRating)).toBeDefined();
    expect(sent("POST")).toEqual([]);

    const five = row(4).getByRole("button", { name: fill(t.bookings.ratingValue, { count: 5 }) });
    fireEvent.click(five);
    expect(five.getAttribute("aria-pressed")).toBe("true");
    fireEvent.change(row(4).getByLabelText(t.bookings.comment), { target: { value: "Neat work" } });
    await act(async () => {
      fireEvent.click(row(4).getByRole("button", { name: t.bookings.sendReview }));
    });
    expect(sent("POST")).toEqual([["POST", "/api/v1/reviews", { bookingId: 4, rating: 5, comment: "Neat work" }]]);
    expect(await row(4).findByText(t.bookings.thanks)).toBeDefined();
  });

  it("saysWhereEachBookingIsAndWhoCancelledIt", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [
        booking(1, "PENDING"),
        booking(2, "CONFIRMED"),
        booking(3, "IN_PROGRESS"),
        booking(4, "COMPLETED"),
        booking(5, "CANCELLED", { cancelledBy: "WORKER" }),
        booking(6, "CANCELLED", { cancelledBy: "CUSTOMER" }),
        booking(7, "CANCELLED"),
      ],
    }));
    answers.set("GET /api/v1/reviews/worker/104?size=50", () => ({ content: [] }));
    open(<BookingsPage />);
    await screen.findByText("Worker 7");

    expect(row(1).getByText(t.bookings.status.PENDING)).toBeDefined();
    expect(row(2).getByText(t.bookings.status.CONFIRMED)).toBeDefined();
    expect(row(3).getByText(t.bookings.status.IN_PROGRESS)).toBeDefined();
    expect(row(4).getByText(t.bookings.status.COMPLETED)).toBeDefined();
    expect(row(5).getByText(t.bookings.declined)).toBeDefined();
    expect(row(5).queryByText(t.bookings.status.CANCELLED)).toBeNull();
    expect(row(6).getByText(t.bookings.status.CANCELLED)).toBeDefined();
    expect(row(7).getByText(t.bookings.status.CANCELLED)).toBeDefined();
  });

  it("showsThePriceFixedWhenBooked", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [booking(1, "PENDING", { quotedDailyRate: 650, quotedTotal: 1300 }), booking(2, "PENDING")],
    }));
    open(<BookingsPage />);
    await screen.findByText("Worker 2");

    expect(row(1).getByText("₹1,300 नकद (₹650 रोज़ × 2 दिन)")).toBeDefined();
    expect(row(2).queryByText(/नकद/)).toBeNull();
  });

  it("opensTheBookingsMessagesAndSendsOne", async () => {
    let thread = [
      { id: 1, from: "CUSTOMER", mine: true, body: "Please bring a ladder", createdAt: "2027-01-14T10:00:00Z" },
      { id: 2, from: "WORKER", mine: false, body: "I will", createdAt: "2027-01-14T10:05:00Z" },
    ];
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({ content: [booking(1, "CONFIRMED")] }));
    answers.set("GET /api/v1/bookings/1/messages", () => thread);
    answers.set("POST /api/v1/bookings/1/messages", (body) => {
      const sentMessage = { id: 3, from: "CUSTOMER", mine: true, body: (body as { body: string }).body, createdAt: "2027-01-14T11:00:00Z" };
      thread = [...thread, sentMessage];
      return sentMessage;
    });
    open(<BookingsPage />);
    await screen.findByText("Worker 1");
    expect(sent("GET").map(([, path]) => path)).not.toContain("/api/v1/bookings/1/messages");

    const toggle = row(1).getByRole("button", { name: hi.messages.show });
    fireEvent.click(toggle);
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    expect(await row(1).findByText("Please bring a ladder")).toBeDefined();
    const items = row(1).getAllByRole("listitem");
    expect(items.map((item) => item.textContent?.split(" · ")[0])).toEqual([hi.messages.you, hi.messages.WORKER]);
    expect(row(1).getByText(hi.messages.warning)).toBeDefined();

    const box = row(1).getByLabelText(hi.messages.label);
    fireEvent.change(box, { target: { value: "  Come at 9  " } });
    expect(row(1).getByText("13/500")).toBeDefined();
    await act(async () => {
      fireEvent.click(row(1).getByRole("button", { name: hi.messages.send }));
    });
    expect(sent("POST")).toEqual([["POST", "/api/v1/bookings/1/messages", { body: "Come at 9" }]]);
    // Read again after sending: the newest at the bottom.
    expect(await row(1).findByText("Come at 9")).toBeDefined();
    expect(row(1).getAllByRole("listitem").at(-1)?.textContent).toContain("Come at 9");
    expect((box as HTMLTextAreaElement).value).toBe("");
  });

  it("aFinishedBookingsMessagesAreReadOnly", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({ content: [booking(1, "CANCELLED")] }));
    answers.set("GET /api/v1/bookings/1/messages", () => []);
    open(<BookingsPage />);
    await screen.findByText("Worker 1");

    fireEvent.click(row(1).getByRole("button", { name: hi.messages.show }));
    expect(await row(1).findByText(hi.messages.empty)).toBeDefined();
    expect(row(1).getByText(hi.messages.readOnly)).toBeDefined();
    expect(row(1).queryByLabelText(hi.messages.label)).toBeNull();
  });

  it("asksAnOldSessionToLogInAgain", async () => {
    state.session = { ...meena, customerId: undefined };
    open(<BookingsPage />);
    expect(await screen.findByText(t.bookings.noCustomer)).toBeDefined();
    expect(sent("GET")).toEqual([]);
  });
});
