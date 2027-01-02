// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import r from "@/i18n/messages/ratings/hi.json";
import type { CustomerBooking } from "@/lib/api/customer";
import { ApiError } from "@/lib/api/errors";
import type { PublicReview, RatingSummary } from "@/lib/api/ratings";
import AdminReviewsPage from "@/app/admin/reviews/page";
import BookingsPage from "@/app/customer/bookings/page";
import WorkerProfilePage from "@/app/customer/worker/page";
import WorkerFeedbackPage from "@/app/worker/feedback/page";

type Answer = (body: unknown) => unknown;
const answers = vi.hoisted(() => new Map<string, Answer>());
const state = vi.hoisted(() => ({ params: new URLSearchParams(), session: null as unknown }));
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
  outbox: { list: vi.fn(async () => []), add: vi.fn() },
}));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => state.session,
  ROLE_HOME: { CUSTOMER: "/customer/", WORKER: "/worker/", ADMIN: "/admin/" },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => state.params,
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const customer = { userId: 9, role: "CUSTOMER", name: "Meena", refreshToken: "r1", customerId: 41 };
const worker = { userId: 7, role: "WORKER", name: "Asha Devi", refreshToken: "r2" };
const admin = { userId: 1, role: "ADMIN", name: "Coordinator", refreshToken: "r3" };

const fill = (template: string, values: Record<string, string | number>) =>
  template.replace(/\{(\w+)\}/g, (whole, key: string) => (key in values ? String(values[key]) : whole));

const requests = () => services.api.request.mock.calls.map(([method, path, body]) => [method, path, body]);
const sent = (method: string) => requests().filter(([m]) => m === method);

const summary = (more: Partial<RatingSummary> = {}): RatingSummary => ({
  averageRating: 4.5,
  totalReviews: 2,
  punctuality: 5,
  workQuality: 4,
  behaviour: 4,
  cleanliness: null,
  ...more,
});

const review = (id: number, more: Partial<PublicReview> = {}): PublicReview => ({
  id,
  rating: 5,
  punctuality: 5,
  workQuality: 4,
  behaviour: null,
  cleanliness: null,
  comment: `Comment ${id}`,
  reviewerName: "Meena S.",
  createdAt: "2027-01-02T10:00:00",
  ...more,
});

const page = (content: PublicReview[], number = 0, totalPages = 1) => ({
  content,
  page: { size: 10, number, totalElements: content.length, totalPages },
});

const booking = (id: number, status: CustomerBooking["status"]): CustomerBooking => ({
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
  durationDays: 1,
  status,
  address: null,
  notes: null,
  createdAt: "2027-01-10T10:00:00",
});

function open(node: ReactNode, session: unknown, params = "") {
  state.session = session;
  state.params = new URLSearchParams(params);
  return render(node, { wrapper: I18nProvider });
}

beforeEach(() => {
  answers.clear();
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
  Object.defineProperty(navigator, "onLine", { configurable: true, get: () => true });
});

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("rating a completed booking", () => {
  const row = (id: number) => within(screen.getByText(`Worker ${id}`).closest("li") as HTMLElement);
  const rate = (id: number) => fill(r.form.open, { name: `Worker ${id}` });

  function listBookings() {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [booking(1, "CONFIRMED"), booking(4, "COMPLETED"), booking(6, "COMPLETED")],
    }));
    // Booking 6 is rated already.
    answers.set("GET /api/v1/me/reviews", () => [
      { id: 1, bookingId: 6, rating: 4, punctuality: 5, workQuality: null, behaviour: null, cleanliness: null, comment: "Good", createdAt: "2027-01-05T10:00:00" },
    ]);
  }

  it("offersRatingOnlyOnACompletedJobAndShowsAGivenOneReadOnly", async () => {
    listBookings();
    open(<BookingsPage />, customer);
    await screen.findByText("Worker 4");

    expect(row(1).queryByRole("button", { name: rate(1) })).toBeNull();
    expect(row(4).getByRole("button", { name: rate(4) })).toBeDefined();
    expect(row(6).queryByRole("button", { name: rate(6) })).toBeNull();
    expect(row(6).getByText(`${r.form.yours}:`)).toBeDefined();
    expect(row(6).getByText(`${r.parts.punctuality} 5/5`)).toBeDefined();
    expect(row(6).getByText("Good")).toBeDefined();
  });

  it("sendsTheOverallThePartsAndTheCommentThenThanksAndLocks", async () => {
    listBookings();
    answers.set("POST /api/v1/reviews", (body) => ({ id: 2, createdAt: "2027-01-14T10:00:00", comment: null, punctuality: null, workQuality: null, behaviour: null, cleanliness: null, ...(body as object) }));
    open(<BookingsPage />, customer);
    await screen.findByText("Worker 4");

    fireEvent.click(row(4).getByRole("button", { name: rate(4) }));
    // The overall rating is needed; nothing is sent without it.
    fireEvent.click(row(4).getByRole("button", { name: r.form.send }));
    expect(row(4).getByRole("alert").textContent).toBe(r.form.needsOverall);
    expect(sent("POST")).toEqual([]);

    const star = (part: string, count: number) =>
      row(4).getByRole("button", { name: fill(r.form.star, { part, count }) }) as HTMLButtonElement;
    // Each star is a 48 px target, named for what it rates.
    expect(star(r.form.overallPart, 5).className).toContain("min-h-12");
    expect(star(r.form.overallPart, 5).className).toContain("min-w-12");
    fireEvent.click(star(r.form.overallPart, 5));
    expect(star(r.form.overallPart, 5).getAttribute("aria-pressed")).toBe("true");
    fireEvent.click(star(r.parts.punctuality, 4));
    fireEvent.click(star(r.parts.cleanliness, 3));
    fireEvent.change(row(4).getByLabelText(r.form.comment), { target: { value: "  Neat work " } });
    expect((row(4).getByLabelText(r.form.comment) as HTMLTextAreaElement).maxLength).toBe(500);
    await act(async () => {
      fireEvent.click(row(4).getByRole("button", { name: r.form.send }));
    });

    expect(sent("POST")).toEqual([
      ["POST", "/api/v1/reviews", { bookingId: 4, rating: 5, punctuality: 4, cleanliness: 3, comment: "Neat work" }],
    ]);
    expect(await row(4).findByText(r.form.thanks)).toBeDefined();
    expect(row(4).queryByRole("button", { name: r.form.send })).toBeNull();
    expect(row(4).queryByRole("button", { name: rate(4) })).toBeNull();
    expect(row(4).getByText("Neat work")).toBeDefined();
  });

  it("saysWhyTheServerRefused", async () => {
    listBookings();
    answers.set("POST /api/v1/reviews", () => {
      throw new ApiError(409, { message: "Review already exists for booking id=4" });
    });
    open(<BookingsPage />, customer);
    await screen.findByText("Worker 4");
    fireEvent.click(row(4).getByRole("button", { name: rate(4) }));
    fireEvent.click(row(4).getByRole("button", { name: fill(r.form.star, { part: r.form.overallPart, count: 3 }) }));
    await act(async () => {
      fireEvent.click(row(4).getByRole("button", { name: r.form.send }));
    });
    expect(row(4).getByRole("alert").textContent).toBe(r.form.error.already);
    // The form stays, to try again or close.
    expect(row(4).getByRole("button", { name: r.form.notNow })).toBeDefined();
  });
});

describe("a worker's profile", () => {
  function listWorker() {
    answers.set("GET /api/v1/workers/5", () => ({ id: 5, name: "Ravi Kumar", pincode: "462001", available: true }));
    answers.set("GET /api/v1/workers/5/skills", () => []);
    answers.set("GET /api/v1/workers/5/rating", () => summary());
  }

  it("showsMentorVerificationAndTheCustomerRatingAsTwoSeparateBlocks", async () => {
    listWorker();
    answers.set("GET /api/v1/reviews/worker/5?page=0", () => page([review(1), review(2, { reviewerName: null })]));
    open(<WorkerProfilePage />, customer, "id=5");

    const mentor = await screen.findByRole("region", { name: r.profile.mentorTitle });
    const rating = screen.getByRole("region", { name: r.profile.customerTitle });
    expect(within(mentor).getByText(r.profile.mentorNone)).toBeDefined();
    // Nothing of the customers' rating is in the mentor block.
    expect(within(mentor).queryByText(/4[.,]5/)).toBeNull();
    expect(within(rating).getByText(fill(r.outOf, { rating: "4.5" }))).toBeDefined();
    expect(within(rating).getByText(fill(r.fromMany, { count: 2 }))).toBeDefined();
    for (const part of ["punctuality", "workQuality", "behaviour", "cleanliness"] as const) {
      expect(within(rating).getByText(r.parts[part])).toBeDefined();
    }
    expect(within(rating).getByText(fill(r.outOf, { rating: "5.0" }))).toBeDefined();
    expect(within(rating).getByText(r.partNotGiven)).toBeDefined();
    expect(screen.getByText(r.profile.separate)).toBeDefined();

    const reviews = screen.getByRole("region", { name: r.profile.latest });
    expect(within(reviews).getByText("Comment 1")).toBeDefined();
    expect(within(reviews).getAllByText(/Meena S\./)).toHaveLength(1);
    expect(within(reviews).getByText(new RegExp(r.aCustomer))).toBeDefined();
  });

  it("loadsTheNextTenReviewsOnRequest", async () => {
    listWorker();
    answers.set("GET /api/v1/reviews/worker/5?page=0", () => page([review(1)], 0, 2));
    answers.set("GET /api/v1/reviews/worker/5?page=1", () => page([review(11)], 1, 2));
    open(<WorkerProfilePage />, customer, "id=5");
    await screen.findByText("Comment 1");
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: r.more }));
    });
    expect(screen.getByText("Comment 11")).toBeDefined();
    expect(screen.queryByRole("button", { name: r.more })).toBeNull();
  });

  it("saysSoWhenNobodyHasRatedYet", async () => {
    listWorker();
    answers.set("GET /api/v1/workers/5/rating", () => summary({ averageRating: 0, totalReviews: 0, punctuality: null, workQuality: null, behaviour: null }));
    answers.set("GET /api/v1/reviews/worker/5?page=0", () => page([]));
    open(<WorkerProfilePage />, customer, "id=5");
    const rating = await screen.findByRole("region", { name: r.profile.customerTitle });
    expect(await within(rating).findByText(r.noRatings)).toBeDefined();
    expect(screen.getByText(r.profile.noReviews)).toBeDefined();
  });
});

describe("the worker's own feedback", () => {
  it("showsTheirAveragesAndReviewsApartFromMentorSkills", async () => {
    answers.set("GET /api/v1/me/feedback?page=0", () => ({ rating: summary(), reviews: page([review(3)]) }));
    open(<WorkerFeedbackPage />, worker);

    expect(await screen.findByText("Comment 3")).toBeDefined();
    expect(screen.getByRole("heading", { level: 1, name: r.feedback.title })).toBeDefined();
    expect(screen.getByText(r.feedback.note)).toBeDefined();
    expect(screen.getByText(fill(r.outOf, { rating: "4.5" }))).toBeDefined();
    expect(screen.getByRole("link", { name: r.feedback.back }).getAttribute("href")).toBe("/worker/");
    // Online only: nothing goes through the outbox.
    expect(services.outbox.add).not.toHaveBeenCalled();
  });

  it("saysWhenNobodyHasRatedThem", async () => {
    answers.set("GET /api/v1/me/feedback?page=0", () => ({
      rating: summary({ averageRating: 0, totalReviews: 0, punctuality: null, workQuality: null, behaviour: null }),
      reviews: page([]),
    }));
    open(<WorkerFeedbackPage />, worker);
    expect(await screen.findByText(r.feedback.empty)).toBeDefined();
    expect(screen.getByText(r.noRatings)).toBeDefined();
  });

  it("showsTheOfflineNoticeWithNoNetwork", async () => {
    Object.defineProperty(navigator, "onLine", { configurable: true, get: () => false });
    open(<WorkerFeedbackPage />, worker);
    expect(await screen.findByText(hi.results.offline)).toBeDefined();
    expect(await screen.findByRole("button", { name: r.feedback.retry })).toBeDefined();
  });
});

describe("hiding a review", () => {
  it("anAdminHidesOneAfterConfirming", async () => {
    answers.set("GET /api/v1/admin/reviews?page=0", () =>
      page([{ ...review(8), workerId: 5, workerName: "Ravi Kumar", hidden: false, hiddenAt: null } as PublicReview]),
    );
    answers.set("POST /api/v1/admin/reviews/8/hide", () => ({
      ...review(8),
      workerId: 5,
      workerName: "Ravi Kumar",
      hidden: true,
      hiddenAt: "2027-01-14T10:00:00Z",
    }));
    open(<AdminReviewsPage />, admin);
    fireEvent.click(await screen.findByRole("button", { name: r.admin.hide }));
    expect(sent("POST")).toEqual([]);
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: r.admin.yesHide }));
    });
    expect(sent("POST")).toEqual([["POST", "/api/v1/admin/reviews/8/hide", undefined]]);
    expect(screen.getByText(r.admin.hidden)).toBeDefined();
    expect(screen.queryByRole("button", { name: r.admin.hide })).toBeNull();
  });
});
