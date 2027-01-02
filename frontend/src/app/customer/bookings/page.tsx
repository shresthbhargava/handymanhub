"use client";

import { useTranslations } from "next-intl";
import { useCallback, useEffect, useMemo, useState } from "react";
import { BookingLinks } from "@/components/account/BookingLinks";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { BookingThread } from "@/components/BookingThread";
import { RateBooking } from "@/components/ratings/RateBooking";
import { Button } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { CalendarIcon, ChatIcon, HouseIcon, RetryIcon } from "@/components/ui/icons";
import { Badge, Notice, type BadgeTone } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import { refusalOf, type CustomerBooking } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import { ratingsApi, type OwnReview } from "@/lib/api/ratings";
import type { BookingStatus } from "@/lib/api/types";
import { rupees } from "@/lib/money";
import { useServices } from "@/lib/services";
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

function BookingsFor({ customer: { client, session } }: { customer: Customer }) {
  const t = useTranslations("customer.bookings");
  const tResults = useTranslations("results");
  const tMessages = useTranslations("messages");
  const { locale } = useLocale();
  const online = useIsOnline();
  const customerId = session.customerId;
  const { api } = useServices();
  const ratings = useMemo(() => ratingsApi(api, session.userId), [api, session.userId]);

  const load = useCallback(async () => {
    const [bookings, own] = await Promise.all([
      client.bookings(customerId!),
      // Without them, the rate button shows; the server refuses a second rating.
      ratings.ownReviews().catch((e) => (console.warn("Could not read own ratings", e), [] as OwnReview[])),
    ]);
    const reviews: Record<number, OwnReview> = Object.fromEntries(own.map((review) => [review.bookingId, review]));
    return { bookings, reviews };
  }, [client, customerId, ratings]);
  const [loaded, retry] = useLoad(customerId === undefined ? null : load);
  // Changes made on this screen, over what was loaded.
  const [changed, setChanged] = useState<Record<number, CustomerBooking>>({});
  const [rated, setRated] = useState<Record<number, OwnReview>>({});
  const [asking, setAsking] = useState<number | null>(null);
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
  const reviews = { ...loaded.data.reviews, ...rated };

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

              {booking.status === "COMPLETED" && booking.workerId != null && (
                <RateBooking
                  ratings={ratings}
                  bookingId={booking.id}
                  name={name}
                  review={reviews[booking.id]}
                  onRated={(review) => {
                    setDone(null);
                    setRated((all) => ({ ...all, [booking.id]: review }));
                  }}
                />
              )}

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
