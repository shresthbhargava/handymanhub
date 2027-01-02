import type { ApiClient } from "./client";
import { classify } from "./errors";

/** The four parts of a detailed rating, in the order they are shown. */
export const PARTS = ["punctuality", "workQuality", "behaviour", "cleanliness"] as const;
export type Part = (typeof PARTS)[number];

/** The server's limit on a comment (ReviewRequestDto). */
export const COMMENT_MAX = 500;

/**
 * RatingSummaryDto, GET /workers/{id}/rating: the overall average (0 with no
 * reviews) and count, and each part's average (null when no review gave it).
 * Only what customers said: it is never mixed with the mentor-verified skills.
 */
export type RatingSummary = { averageRating: number; totalReviews: number } & Record<Part, number | null>;

/** ReviewResponseDto: a review as anyone reads it. The reviewer is "Meena S." at most. */
export type PublicReview = {
  id: number;
  rating: number;
  comment: string | null;
  reviewerName: string | null;
  createdAt: string;
} & Record<Part, number | null>;

/** OwnReviewDto: the customer's own review, with the booking it is for. */
export type OwnReview = { id: number; bookingId: number; rating: number; comment: string | null; createdAt: string } &
  Record<Part, number | null>;

/** AdminReviewDto. */
export type AdminReview = PublicReview & {
  workerId: number | null;
  workerName: string | null;
  hidden: boolean;
  hiddenAt: string | null;
};

/** What the customer sends: the overall rating is needed, the rest is optional. */
export type NewRating = { bookingId: number; rating: number; comment?: string } & Partial<Record<Part, number>>;

/** A page as the server sends it (Spring's PagedModel). */
export type ReviewPage<T = PublicReview> = { content: T[]; page?: { number: number; totalPages: number } };

export type WorkerFeedback = { rating: RatingSummary; reviews: ReviewPage };

// Online only: a request that hangs fails like no network. Never queued in the outbox.
const TIMEOUT_MS = 30_000;

/** Whether there is a page after this one. */
export const hasMore = (page: ReviewPage<unknown>) =>
  page.page !== undefined && page.page.number + 1 < page.page.totalPages;

/** The ratings API, sent only with this user's token. */
export function ratingsApi(api: ApiClient, userId: number) {
  const opts = { asUser: userId, timeoutMs: TIMEOUT_MS };
  const get = <T>(path: string) => api.request<T>("GET", path, undefined, opts);
  return {
    summary: (workerId: number) => get<RatingSummary>(`/api/v1/workers/${workerId}/rating`),
    reviews: (workerId: number, page = 0) => get<ReviewPage>(`/api/v1/reviews/worker/${workerId}?page=${page}`),
    ownReviews: () => get<OwnReview[]>("/api/v1/me/reviews"),
    rate: (rating: NewRating) => api.request<OwnReview>("POST", "/api/v1/reviews", rating, opts),
    feedback: (page = 0) => get<WorkerFeedback>(`/api/v1/me/feedback?page=${page}`),
    adminReviews: (page = 0) => get<ReviewPage<AdminReview>>(`/api/v1/admin/reviews?page=${page}`),
    hide: (id: number) => api.request<AdminReview>("POST", `/api/v1/admin/reviews/${id}/hide`, undefined, opts),
  };
}

export type RatingsApi = ReturnType<typeof ratingsApi>;

export type RateRefusal = "already" | "notAllowed" | "invalid" | "offline" | "failed";

/** Why sending a rating failed, each with its own message. */
export function rateRefusalOf(e: unknown): RateRefusal {
  if (classify(e) === "network") return "offline";
  const status = (e as { status?: number }).status;
  if (status === 409) {
    const message = String((e as { body?: { message?: unknown } }).body?.message ?? "");
    return message.startsWith("Can only review") ? "notAllowed" : "already";
  }
  if (status === 403 || status === 404) return "notAllowed";
  if (status === 400) return "invalid";
  return "failed";
}
