"use client";

import { useState } from "react";
import { Button, TOGGLE } from "@/components/ui/Button";
import { INPUT } from "@/components/ui/Field";
import { StarIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import {
  COMMENT_MAX,
  PARTS,
  rateRefusalOf,
  type OwnReview,
  type Part,
  type RateRefusal,
  type RatingsApi,
} from "@/lib/api/ratings";
import { useIsOnline } from "@/lib/useIsOnline";
import { StarRow } from "./RatingViews";
import { fill, useRatingsMessages } from "./useRatingsMessages";

/**
 * Rating one completed booking: a button that opens the form, the form, and
 * once sent (now or before) the rating as given, which can no longer change.
 * The server takes one rating per booking, from its own customer.
 */
export function RateBooking({
  ratings,
  bookingId,
  name,
  review,
  onRated,
}: {
  ratings: RatingsApi;
  bookingId: number;
  /** The worker's name. */
  name: string;
  /** The customer's rating of this booking, if they have given one. */
  review: OwnReview | undefined;
  onRated: (review: OwnReview) => void;
}) {
  const { r } = useRatingsMessages();
  const online = useIsOnline();
  const [open, setOpen] = useState(false);
  const [justSent, setJustSent] = useState(false);

  if (review) return <GivenRating review={review} thanks={justSent} />;
  if (!open)
    return (
      <Button variant="primary" className="sm:justify-self-start" disabled={!online} onClick={() => setOpen(true)}>
        <StarIcon className="size-5 shrink-0" />
        {fill(r.form.open, { name })}
      </Button>
    );
  return (
    <RatingForm
      ratings={ratings}
      bookingId={bookingId}
      name={name}
      onClose={() => setOpen(false)}
      onSent={(sent) => {
        setJustSent(true);
        onRated(sent);
      }}
    />
  );
}

/** The rating as the customer gave it: read only. */
function GivenRating({ review, thanks }: { review: OwnReview; thanks: boolean }) {
  const { r } = useRatingsMessages();
  const parts = PARTS.filter((part) => review[part] !== null);
  return (
    <div className="grid gap-2">
      {thanks && (
        <Notice tone="ok" role="status">
          {r.form.thanks}
        </Notice>
      )}
      <p className="flex flex-wrap items-center gap-2">
        <span className="font-semibold">{r.form.yours}:</span>
        <StarRow rating={review.rating} />
        {fill(r.outOf, { rating: review.rating })}
      </p>
      {parts.length > 0 && (
        <p className="text-sm text-muted">
          {parts.map((part) => `${r.parts[part]} ${review[part]}/5`).join(" · ")}
        </p>
      )}
      {review.comment && <p className="border-s-4 border-line ps-3 whitespace-pre-wrap">{review.comment}</p>}
    </div>
  );
}

type Stars = { rating: number | null } & Record<Part, number | null>;

function RatingForm({
  ratings,
  bookingId,
  name,
  onSent,
  onClose,
}: {
  ratings: RatingsApi;
  bookingId: number;
  name: string;
  onSent: (review: OwnReview) => void;
  onClose: () => void;
}) {
  const { r } = useRatingsMessages();
  const online = useIsOnline();
  const [stars, setStars] = useState<Stars>({
    rating: null,
    punctuality: null,
    workQuality: null,
    behaviour: null,
    cleanliness: null,
  });
  const [comment, setComment] = useState("");
  const [problem, setProblem] = useState<"needsOverall" | RateRefusal | null>(null);
  const [sending, setSending] = useState(false);
  const id = `rate-${bookingId}`;

  async function send() {
    if (stars.rating === null) return setProblem("needsOverall");
    setProblem(null);
    setSending(true);
    const parts = Object.fromEntries(PARTS.filter((part) => stars[part] !== null).map((part) => [part, stars[part]]));
    const text = comment.trim();
    try {
      onSent(await ratings.rate({ bookingId, rating: stars.rating, ...parts, ...(text && { comment: text }) }));
    } catch (e) {
      console.warn(`Could not rate booking ${bookingId}`, e);
      setProblem(rateRefusalOf(e));
      setSending(false);
    }
  }

  const picker = (key: keyof Stars, label: string, big: boolean) => (
    <fieldset key={key} className="m-0 grid min-w-0 gap-2 border-0 p-0">
      <legend className={`mb-2 p-0 ${big ? "font-semibold" : ""}`}>{label}</legend>
      <div className="grid max-w-sm grid-cols-5 gap-2">
        {[1, 2, 3, 4, 5].map((n) => {
          const chosen = stars[key];
          return (
            <button
              key={n}
              type="button"
              className={`${TOGGLE} px-1`}
              aria-pressed={chosen === n}
              aria-label={fill(r.form.star, { part: key === "rating" ? r.form.overallPart : label, count: n })}
              onClick={() => setStars((all) => ({ ...all, [key]: n }))}
            >
              <StarIcon
                className={`size-6 shrink-0 ${chosen !== null && n <= chosen ? "fill-accent text-accent" : ""}`}
                strokeWidth={1.5}
              />
            </button>
          );
        })}
      </div>
    </fieldset>
  );

  return (
    <section
      role="group"
      aria-label={fill(r.form.open, { name })}
      className="grid gap-5 rounded-md border-2 border-ink p-4"
    >
      {picker("rating", r.form.overall, true)}
      <div className="grid gap-4">
        <p className="font-semibold">{r.form.partsTitle}</p>
        {PARTS.map((part) => picker(part, r.parts[part], false))}
      </div>
      <div className="grid gap-1.5">
        <label htmlFor={id} className="text-base font-semibold">
          {r.form.comment}
        </label>
        <textarea
          id={id}
          rows={3}
          maxLength={COMMENT_MAX}
          aria-describedby={`${id}-hint`}
          className={INPUT}
          value={comment}
          onChange={(event) => setComment(event.target.value)}
        />
        <p id={`${id}-hint`} className="text-sm text-muted">
          {r.form.commentHint}
        </p>
      </div>
      <div aria-live="polite">{sending && <p className="text-muted">{r.form.sending}</p>}</div>
      {problem && (
        <p role="alert" className="font-semibold text-danger">
          {problem === "needsOverall" ? r.form.needsOverall : r.form.error[problem]}
        </p>
      )}
      <div className="grid gap-3 sm:grid-cols-2">
        <Button variant="primary" disabled={sending || !online} onClick={() => void send()}>
          {r.form.send}
        </Button>
        <Button variant="secondary" onClick={onClose}>
          {r.form.notNow}
        </Button>
      </div>
    </section>
  );
}
