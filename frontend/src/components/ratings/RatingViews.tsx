"use client";

import { useState } from "react";
import { Button } from "@/components/ui/Button";
import { StarIcon } from "@/components/ui/icons";
import { ROW, ROWS } from "@/components/ui/Screen";
import { hasMore, PARTS, type PublicReview, type RatingSummary, type ReviewPage } from "@/lib/api/ratings";
import { fill, oneDecimal, useRatingsMessages } from "./useRatingsMessages";

/** Five stars, filled to the nearest whole one. Decorative: the text beside them says the rating. */
export function StarRow({ rating, large = false }: { rating: number; large?: boolean }) {
  const filled = Math.round(rating);
  return (
    <span className="inline-flex shrink-0 gap-0.5" aria-hidden="true">
      {[1, 2, 3, 4, 5].map((n) => (
        <StarIcon
          key={n}
          className={`${large ? "size-6" : "size-4.5"} ${n <= filled ? "fill-accent text-on-accent/70" : "text-field"}`}
          strokeWidth={1.5}
        />
      ))}
    </span>
  );
}

/**
 * The customer rating: the overall stars and count, and a bar for each part.
 * Only what customers said, shown as it is: nothing here is mixed with the
 * mentor-verified skills.
 */
export function RatingSummaryView({ summary }: { summary: RatingSummary }) {
  const { r, locale } = useRatingsMessages();
  if (summary.totalReviews === 0) return <p className="mt-3 text-muted">{r.noRatings}</p>;
  const count = summary.totalReviews;
  return (
    <div className="mt-3 grid gap-4">
      <p className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-lg">
        <StarRow rating={summary.averageRating} large />
        <strong className="font-semibold">{fill(r.outOf, { rating: oneDecimal(summary.averageRating, locale) })}</strong>
        <span className="text-muted">{fill(count === 1 ? r.fromOne : r.fromMany, { count })}</span>
      </p>
      <dl className="grid gap-2.5">
        {PARTS.map((part) => {
          const value = summary[part];
          return (
            <div key={part} className="grid grid-cols-[minmax(0,9rem)_minmax(0,1fr)_auto] items-center gap-3">
              <dt className="font-semibold">{r.parts[part]}</dt>
              <span className="h-2.5 overflow-hidden rounded-full bg-line" aria-hidden="true">
                {value !== null && (
                  <span className="block h-full rounded-full bg-accent" style={{ width: `${(value / 5) * 100}%` }} />
                )}
              </span>
              <dd className="text-end text-muted tabular-nums">
                {value === null ? r.partNotGiven : fill(r.outOf, { rating: oneDecimal(value, locale) })}
              </dd>
            </div>
          );
        })}
      </dl>
    </div>
  );
}

/** One review: its stars, who wrote it (first name and initial) and when, its parts and comment. */
export function ReviewItem({ review }: { review: PublicReview }) {
  const { r, locale } = useRatingsMessages();
  const date = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium" }).format(new Date(review.createdAt));
  const parts = PARTS.filter((part) => review[part] !== null);
  return (
    <div className="grid gap-1.5">
      <p className="flex flex-wrap items-center gap-x-2">
        <StarRow rating={review.rating} />
        <strong className="font-semibold">{fill(r.outOf, { rating: review.rating })}</strong>
        <span className="text-sm text-muted">
          {review.reviewerName ?? r.aCustomer} · {date}
        </span>
      </p>
      {parts.length > 0 && (
        <p className="text-sm text-muted">
          {parts.map((part) => `${r.parts[part]} ${review[part]}/5`).join(" · ")}
        </p>
      )}
      {review.comment && <p className="whitespace-pre-wrap">{review.comment}</p>}
    </div>
  );
}

/** Reviews, newest first, with the next page on request. */
export function ReviewList({
  first,
  next,
  empty,
}: {
  first: ReviewPage;
  next: (page: number) => Promise<ReviewPage>;
  empty: string;
}) {
  const { r } = useRatingsMessages();
  const [pages, setPages] = useState<ReviewPage[]>([first]);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const reviews = pages.flatMap((page) => page.content);
  const last = pages[pages.length - 1];

  async function more() {
    setLoading(true);
    setFailed(false);
    try {
      const page = await next((last.page?.number ?? pages.length - 1) + 1);
      setPages((all) => [...all, page]);
    } catch (e) {
      console.warn("Could not load more reviews", e);
      setFailed(true);
    } finally {
      setLoading(false);
    }
  }

  if (reviews.length === 0) return <p className="mt-3 text-muted">{empty}</p>;
  return (
    <>
      <ul className={`mt-3 ${ROWS}`}>
        {reviews.map((review) => (
          <li key={review.id} className={ROW}>
            <ReviewItem review={review} />
          </li>
        ))}
      </ul>
      {failed && (
        <p role="alert" className="mt-3 font-semibold text-danger">
          {r.moreFailed}
        </p>
      )}
      {hasMore(last) && (
        <Button variant="secondary" className="mt-4" disabled={loading} onClick={() => void more()}>
          {r.more}
        </Button>
      )}
    </>
  );
}
