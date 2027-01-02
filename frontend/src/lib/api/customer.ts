import type { ApiClient } from "./client";
import { classify } from "./errors";
import { bookingMessagesApi } from "./messages";
import type { WorkerPage } from "../workerSearch";
import type { BookingStatus } from "./types";

/** SkillResponseDto. */
export type SkillDto = {
  id: number;
  name: string;
  category: string;
  description: string | null;
  tradeId: number | null;
};

/** WorkerSkillResponseDto: one worker with one of their trades, as the search answers. */
export type WorkerMatch = {
  id: number;
  workerId: number;
  workerName: string;
  workerPincode: string | null;
  skillId: number;
  skillName: string;
  skillCategory: string;
  experienceYears: number | null;
  workerAvailable: boolean;
  /** ₹ a day, set by an admin; null when not set. */
  workerDailyRate?: number | null;
};

/** WorkerResponseDto. */
export type WorkerDto = {
  id: number;
  name: string;
  pincode: string | null;
  dailyRate?: number | null;
  available: boolean;
};

/** GET /workers/{id}/rating: averageRating is 0 with no reviews. */
export type Rating = { averageRating: number; totalReviews: number };

/** ReviewResponseDto, the fields shown. */
export type ReviewDto = { id: number; bookingId: number; rating: number; comment: string | null; createdAt: string };

/** BookingResponseDto. */
export type CustomerBooking = {
  id: number;
  customerId: number;
  customerName: string;
  workerId: number | null;
  workerName: string | null;
  contractorId: number | null;
  contractorName: string | null;
  skillId: number;
  skillName: string;
  scheduledDate: string;
  durationDays: number;
  status: BookingStatus;
  /** Set only on a cancelled booking: WORKER when the worker declined it. */
  cancelledBy?: "CUSTOMER" | "WORKER" | "ADMIN" | null;
  /** Fixed by the server when the booking was made; null when the worker had no rate. */
  quotedDailyRate?: number | null;
  quotedTotal?: number | null;
  address: string | null;
  notes: string | null;
  createdAt: string;
};

/** BookingRequestDto, for a worker (never a contractor) here. */
export type NewBooking = {
  customerId: number;
  workerId: number;
  skillId: number;
  scheduledDate: string;
  durationDays: number;
  address: string;
  notes: string;
};

/** ReviewRequestDto: the server takes the worker and customer from the booking. */
export type NewReview = { bookingId: number; rating: number; comment: string };

type Paged<T> = { content: T[] };

// The screens are online-only: a request that hangs fails like no network.
const TIMEOUT_MS = 30_000;
// One page is enough here: nobody has more bookings or reviews on this pilot-sized marketplace.
const PAGE = 50;

/**
 * The marketplace API as a customer uses it. Sent only with this user's token,
 * whoever else this phone has since logged in (ApiClient's asUser).
 */
export function customerApi(api: ApiClient, userId: number) {
  const opts = { asUser: userId, timeoutMs: TIMEOUT_MS };
  const get = <T>(path: string) => api.request<T>("GET", path, undefined, opts);
  const q = encodeURIComponent;
  return {
    skills: () => get<SkillDto[]>("/api/v1/skills"),
    search: (skillId: number, pincode: string) =>
      get<WorkerMatch[]>(`/api/v1/workers/search?skillId=${q(String(skillId))}&pincode=${q(pincode)}`),
    /** GET /api/v1/workers/find with a query from findQuery: filtered, sorted and paged by the server. */
    find: (query: string) => get<WorkerPage>(`/api/v1/workers/find?${query}`),
    worker: (id: number) => get<WorkerDto>(`/api/v1/workers/${id}`),
    rating: (id: number) => get<Rating>(`/api/v1/workers/${id}/rating`),
    workerSkills: (id: number) => get<WorkerMatch[]>(`/api/v1/workers/${id}/skills`),
    reviews: async (id: number) => (await get<Paged<ReviewDto>>(`/api/v1/reviews/worker/${id}?size=${PAGE}`)).content,
    bookings: async (customerId: number) =>
      (await get<Paged<CustomerBooking>>(`/api/v1/bookings/customer/${customerId}?size=${PAGE}`)).content,
    book: (booking: NewBooking) => api.request<CustomerBooking>("POST", "/api/v1/bookings", booking, opts),
    cancel: (id: number) => api.request<CustomerBooking>("PATCH", `/api/v1/bookings/${id}/cancel`, undefined, opts),
    review: (review: NewReview) => api.request<ReviewDto>("POST", "/api/v1/reviews", review, opts),
    ...bookingMessagesApi(api, userId),
  };
}

export type CustomerApi = ReturnType<typeof customerApi>;

/**
 * Why the server refused, each with its own message: the listing is gone (or
 * linked to the pilot, which answers exactly the same), the days are taken, no
 * network, a rule of the form, or anything else.
 */
export type Refusal = "gone" | "taken" | "offline" | "invalid" | "failed";

export function refusalOf(e: unknown): Refusal {
  if (classify(e) === "network") return "offline";
  const status = (e as { status?: number }).status;
  if (status === 404) return "gone";
  if (status === 409) return "taken";
  if (status === 400) return "invalid";
  return "failed";
}

export const isPincode = (value: string) => /^\d{6}$/.test(value);

/** Today's date in India, as the server reads a booking's date. */
export const todayInIndia = () => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
