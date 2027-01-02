"use client";

import { useTranslations } from "next-intl";
import { useCallback, useEffect, useState } from "react";
import { BookingLinks } from "@/components/account/BookingLinks";
import { CustomerGate, Stars, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { BookingThread } from "@/components/BookingThread";
import { Button, TOGGLE } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { INPUT } from "@/components/ui/Field";
import { CalendarIcon, ChatIcon, HouseIcon, RetryIcon, StarIcon } from "@/components/ui/icons";
import { Badge, Notice, type BadgeTone } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import { refusalOf, type CustomerApi, type CustomerBooking } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import type { BookingStatus } from "@/lib/api/types";
import { rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";

/** The customer's bookings: cancel one not yet under way, review one that is done. */
export default function CustomerBookingsPage() {
  return (
    <CustomerGate>
      <Bookings />
    </CustomerGate>
  );
}

function Bookings() {
  const customer = useCustomer();
  return customer ? <BookingsFor customer={customer} /> : <Loading />;
}

const TONES: Record<BookingStatus, BadgeTone> = {
  PENDING: "new",
  CONFIRMED: "ok",
  IN_PROGRESS: "neutral",
  COMPLETED: "neutral",
  CANCELLED: "danger",
};

// The server lets a customer cancel only these (BookingService.cancel).
const CANCELLABLE: BookingStatus[] = ["PENDING", "CONFIRMED"];

// The server takes messages only on these (BookingMessageService).
const TALKING: BookingStatus[] = ["PENDING", "CONFIRMED", "IN_PROGRESS"];

/** Waiting for worker → Accepted → Work started → Done, or declined by the worker, or cancelled. */
function statusLabel(booking: CustomerBooking): "declined" | `status.${BookingStatus}` {
  return booking.status === "CANCELLED" && booking.cancelledBy === "WORKER" ? "declined" : `status.${booking.status}`;
}

type Failure = "changed" | "offline" | "failed";

function failureOf(e: unknown): Failure {
  const refusal = refusalOf(e);
  if (refusal === "offline") return "offline";
  return classify(e) === "permanent" ? "changed" : "failed";
}

/** The rating each reviewed booking got, read from its worker's reviews. */
async function reviewsOf(client: CustomerApi, bookings: CustomerBooking[]) {
  const workers = new Set(bookings.filter((b) => b.status === "COMPLETED" && b.workerId).map((b) => b.workerId!));
  const ratings: Record<number, number> = {};
  await Promise.all(
    [...workers].map((id) =>
      client.reviews(id).then(
        (reviews) => reviews.forEach((review) => (ratings[review.bookingId] = review.rating)),
        // Without them, the review button shows; the server refuses a second review.
        (e) => console.warn(`No reviews for worker ${id}`, e),
      ),
    ),
  );
  return ratings;
}

function BookingsFor({ customer: { client, session } }: { customer: Customer }) {
  const t = useTranslations("customer.bookings");
  const tResults = useTranslations("results");
  const tMessages = useTranslations("messages");
  const { locale } = useLocale();
  const online = useIsOnline();
  const customerId = session.customerId;

  const load = useCallback(async () => {
    const bookings = await client.bookings(customerId!);
    return { bookings, ratings: await reviewsOf(client, bookings) };
  }, [client, customerId]);
  const [loaded, retry] = useLoad(customerId === undefined ? null : load);
  // Changes made on this screen, over what was loaded.
  const [changed, setChanged] = useState<Record<number, CustomerBooking>>({});
  const [rated, setRated] = useState<Record<number, number>>({});
  const [asking, setAsking] = useState<number | null>(null);
  const [reviewing, setReviewing] = useState<number | null>(null);
  const [talking, setTalking] = useState<number | null>(null);
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<Failure | null>(null);
  const [done, setDone] = useState<string | null>(null);

  // A fresh list replaces what this screen changed.
  useEffect(() => {
    if (loaded.state !== "done") return;
    queueMicrotask(() => setChanged({}));
  }, [loaded]);

  // A date with no time: read and written as UTC, so no time zone moves it.
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "UTC" });
  const date = (day: string) => format.format(new Date(day));

  async function cancel(id: number) {
    setAsking(null);
    setSending(true);
    setFailure(null);
    setDone(null);
    try {
      const cancelled = await client.cancel(id);
      setChanged((all) => ({ ...all, [id]: cancelled }));
      setDone(t("cancelled"));
    } catch (e) {
      console.warn(`Could not cancel booking ${id}`, e);
      const why = failureOf(e);
      setFailure(why);
      if (why === "changed") retry();
    } finally {
      setSending(false);
    }
  }

  const header = (
    <>
      <BackLink href="/customer/">{t("back")}</BackLink>
      <Title>{t("title")}</Title>
      {!online && (
        <Notice tone="offline" role="status" className="mt-4">
          {tResults("offline")}
        </Notice>
      )}
    </>
  );

  if (customerId === undefined)
    return (
      <Screen word="bookings">
        {header}
        <Notice tone="info" role="alert" className="mt-5">
          {t("noCustomer")}
        </Notice>
      </Screen>
    );
  if (loaded.state === "loading")
    return (
      <Screen word="bookings">
        {header}
        <Loading inline />
      </Screen>
    );
  if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    return (
      <Screen word="bookings">
        {header}
        <Notice tone={offline ? "offline" : "danger"} role="alert" className="mt-5">
          {offline ? tResults("offline") : t("failed")}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {t("retry")}
        </Button>
      </Screen>
    );
  }

  const bookings = loaded.data.bookings.map((b) => changed[b.id] ?? b);
  const ratings = { ...loaded.data.ratings, ...rated };

  return (
    <Screen word="bookings">
      {header}
      <div aria-live="polite">
        {sending && <p className="mt-4 text-muted">{t("sending")}</p>}
        {done && (
          <Notice tone="ok" className="mt-4">
            {done}
          </Notice>
        )}
      </div>
      {failure && (
        <Notice tone={failure === "offline" ? "offline" : "danger"} role="alert" className="mt-4">
          {t(`error.${failure}`)}
        </Notice>
      )}
      {bookings.length === 0 && <p className="mt-5 text-muted">{t("empty")}</p>}
      <ul className="mt-5 grid gap-4">
        {bookings.map((booking) => {
          const name = booking.workerName ?? booking.contractorName ?? "";
          const rating = ratings[booking.id];
          return (
            <Card as="li" key={booking.id} className="grid gap-3">
              <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1.5">
                <div className="min-w-0">
                  <strong className="block font-display text-lg leading-snug font-bold wrap-break-word">{name}</strong>
                  <p className="text-muted">{booking.skillName}</p>
                </div>
                <Badge tone={TONES[booking.status]}>{t(statusLabel(booking))}</Badge>
              </div>
              <div className="grid gap-1.5">
                <p className="flex items-start gap-2.5">
                  <CalendarIcon className="mt-0.5 size-5 shrink-0 text-muted" />
                  <span>
                    {t("scheduled", { date: date(booking.scheduledDate) })}
                    <br />
                    {t("days", { count: booking.durationDays })}
                  </span>
                </p>
                {booking.address && (
                  <p className="flex items-start gap-2.5">
                    <HouseIcon className="mt-0.5 size-5 shrink-0 text-muted" />
                    <span className="whitespace-pre-wrap">{booking.address}</span>
                  </p>
                )}
              </div>
              {booking.notes && (
                <p className="border-s-4 border-line ps-3 text-muted whitespace-pre-wrap">{booking.notes}</p>
              )}
              {booking.quotedTotal != null && booking.quotedDailyRate != null && (
                <p className="font-semibold">
                  {t("price", {
                    total: rupees(booking.quotedTotal, locale),
                    rate: rupees(booking.quotedDailyRate, locale),
                    count: booking.durationDays,
                  })}
                </p>
              )}

              {CANCELLABLE.includes(booking.status) &&
                (asking === booking.id ? (
                  <section
                    role="group"
                    aria-label={t("confirmCancel", { name })}
                    className="grid gap-3 rounded-md border-2 border-ink p-4"
                  >
                    <p className="font-semibold">{t("confirmCancel", { name })}</p>
                    <div className="grid gap-3 sm:grid-cols-2">
                      <Button variant="danger" disabled={sending || !online} onClick={() => void cancel(booking.id)}>
                        {t("yesCancel")}
                      </Button>
                      <Button variant="secondary" onClick={() => setAsking(null)}>
                        {t("keep")}
                      </Button>
                    </div>
                  </section>
                ) : (
                  <Button
                    variant="secondary"
                    className="sm:justify-self-start"
                    disabled={sending || !online}
                    onClick={() => {
                      setFailure(null);
                      setDone(null);
                      setAsking(booking.id);
                    }}
                  >
                    {t("cancel")}
                  </Button>
                ))}

              {booking.status === "COMPLETED" &&
                booking.workerId != null &&
                (rating !== undefined ? (
                  <>
                    <p className="flex flex-wrap items-center gap-2">
                      <Stars rating={rating} />
                      {t("reviewed", { rating })}
                    </p>
                    {rated[booking.id] !== undefined && (
                      <Notice tone="ok" role="status">
                        {t("thanks")}
                      </Notice>
                    )}
                  </>
                ) : reviewing === booking.id ? (
                  <ReviewForm
                    client={client}
                    bookingId={booking.id}
                    name={name}
                    onSent={(stars) => {
                      setRated((all) => ({ ...all, [booking.id]: stars }));
                      setReviewing(null);
                    }}
                    onClose={() => setReviewing(null)}
                  />
                ) : (
                  <Button
                    variant="primary"
                    className="sm:justify-self-start"
                    disabled={!online}
                    onClick={() => {
                      setDone(null);
                      setReviewing(booking.id);
                    }}
                  >
                    <StarIcon className="size-5 shrink-0" />
                    {t("review", { name })}
                  </Button>
                ))}

              <BookingLinks booking={booking} />
              {booking.workerId != null && (
                <>
                  <Button
                    variant="secondary"
                    className="sm:justify-self-start"
                    aria-expanded={talking === booking.id}
                    onClick={() => setTalking(talking === booking.id ? null : booking.id)}
                  >
                    <ChatIcon className="size-5 shrink-0" />
                    {tMessages(talking === booking.id ? "hide" : "show")}
                  </Button>
                  {talking === booking.id && (
                    <BookingThread client={client} bookingId={booking.id} open={TALKING.includes(booking.status)} />
                  )}
                </>
              )}
            </Card>
          );
        })}
      </ul>
    </Screen>
  );
}

function ReviewForm({
  client,
  bookingId,
  name,
  onSent,
  onClose,
}: {
  client: CustomerApi;
  bookingId: number;
  name: string;
  onSent: (rating: number) => void;
  onClose: () => void;
}) {
  const t = useTranslations("customer.bookings");
  const online = useIsOnline();
  const [rating, setRating] = useState<number | null>(null);
  const [comment, setComment] = useState("");
  const [problem, setProblem] = useState<"needsRating" | "invalid" | "offline" | "failed" | null>(null);
  const [sending, setSending] = useState(false);
  const id = `review-${bookingId}`;

  async function send() {
    if (rating === null) return setProblem("needsRating");
    setProblem(null);
    setSending(true);
    try {
      await client.review({ bookingId, rating, comment: comment.trim() });
      onSent(rating);
    } catch (e) {
      console.warn(`Could not review booking ${bookingId}`, e);
      const refusal = refusalOf(e);
      setProblem(refusal === "offline" ? "offline" : refusal === "invalid" ? "invalid" : "failed");
      setSending(false);
    }
  }

  return (
    <section role="group" aria-label={t("review", { name })} className="grid gap-4 rounded-md border-2 border-ink p-4">
      <fieldset className="m-0 grid min-w-0 gap-2 border-0 p-0">
        <legend className="mb-2 p-0 font-semibold">{t("rating")}</legend>
        <div className="grid max-w-sm grid-cols-5 gap-2">
          {[1, 2, 3, 4, 5].map((n) => (
            <button
              key={n}
              type="button"
              className={`${TOGGLE} gap-1 px-1`}
              aria-pressed={rating === n}
              aria-label={t("ratingValue", { count: n })}
              onClick={() => setRating(n)}
            >
              <StarIcon className="size-5 shrink-0" />
              {n}
            </button>
          ))}
        </div>
      </fieldset>
      <div className="grid gap-1.5">
        <label htmlFor={id} className="text-base font-semibold">
          {t("comment")}
        </label>
        <textarea
          id={id}
          rows={3}
          maxLength={1000}
          aria-describedby={`${id}-hint`}
          className={INPUT}
          value={comment}
          onChange={(event) => setComment(event.target.value)}
        />
        <p id={`${id}-hint`} className="text-sm text-muted">
          {t("commentHint")}
        </p>
      </div>
      {problem && (
        <p role="alert" className="font-semibold text-danger">
          {problem === "needsRating" ? t("reviewNeedsRating") : t(`reviewError.${problem}`)}
        </p>
      )}
      <div className="grid gap-3 sm:grid-cols-2">
        <Button variant="primary" disabled={sending || !online} onClick={() => void send()}>
          {t("sendReview")}
        </Button>
        <Button variant="secondary" onClick={onClose}>
          {t("notNow")}
        </Button>
      </div>
    </section>
  );
}
