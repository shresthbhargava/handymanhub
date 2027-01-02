"use client";

import { useTranslations } from "next-intl";
import { useMemo, useState } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import { classify } from "@/lib/api/errors";
import { bookingMessagesApi } from "@/lib/api/messages";
import type { BookingStatus, MyBookingDto } from "@/lib/api/types";
import { useServices } from "@/lib/services";
import { rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";
import { useSaved } from "@/lib/useSaved";
import { BookingThread } from "./BookingThread";
import { Loading } from "./Loading";
import { Button } from "./ui/Button";
import { Card } from "./ui/Card";
import { CalendarIcon, ChatIcon, HouseIcon, RetryIcon } from "./ui/icons";
import { Badge, Notice, type BadgeTone } from "./ui/Notice";
import { BackLink, Screen, Title } from "./ui/Screen";

const PATH = "/api/v1/me/bookings";

const TONES: Record<BookingStatus, BadgeTone> = {
  PENDING: "new",
  CONFIRMED: "neutral",
  IN_PROGRESS: "neutral",
  COMPLETED: "ok",
  CANCELLED: "danger",
};

/** What the server lets the worker do from each status. */
const ACTIONS = {
  PENDING: [
    { label: "accept", next: "CONFIRMED" },
    { label: "decline", next: "CANCELLED" },
  ],
  CONFIRMED: [{ label: "start", next: "IN_PROGRESS" }],
  IN_PROGRESS: [{ label: "complete", next: "COMPLETED" }],
  COMPLETED: [],
  CANCELLED: [],
} as const;

type Move = { id: number; next: BookingStatus };

// The server takes messages only on these (BookingMessageService).
const TALKING: BookingStatus[] = ["PENDING", "CONFIRMED", "IN_PROGRESS"];
type Failure = "changed" | "network" | "failed";

/** Today's date in India, as the server reads a job's scheduled date. */
const todayInIndia = () => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());

function failureOf(e: unknown): Failure {
  const kind = classify(e);
  if (kind === "network") return "network";
  return kind === "permanent" ? "changed" : "failed";
}

/**
 * The worker's bookings. The last list loaded is kept on this phone, so the
 * address still shows at a job site with no network; changing one needs it.
 */
export function MyBookings({ userId }: { userId: number }) {
  const t = useTranslations("bookings");
  const tMessages = useTranslations("messages");
  const { locale } = useLocale();
  const { api, session } = useServices();
  const messages = useMemo(() => bookingMessagesApi(api, userId), [api, userId]);
  const [talking, setTalking] = useState<number | null>(null);
  const online = useIsOnline();
  const [reload, setReload] = useState(0);
  const { data, offline, answeredKey } = useSaved<MyBookingDto[]>(userId, PATH, reload);
  const [asking, setAsking] = useState<Move | null>(null);
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<Failure | null>(null);

  // A date with no time: read and written as UTC, so no time zone moves it.
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "UTC" });
  const date = (day: string) => format.format(new Date(day));

  async function move({ id, next }: Move) {
    setAsking(null);
    setSending(true);
    setFailure(null);
    try {
      const moved = await api.request<MyBookingDto>(
        "POST",
        `${PATH}/${id}/status`,
        { next },
        { asUser: userId, timeoutMs: 30_000 },
      );
      // Kept first, so that a reload that fails can't show the old status.
      await session
        .keepSaved(
          userId,
          PATH,
          data?.map((each) => (each.id === id ? moved : each)),
        )
        .catch((e) => console.warn("Could not save for offline use", e));
    } catch (e) {
      console.warn(`Could not move booking ${id}`, e);
      setFailure(failureOf(e));
    } finally {
      setSending(false);
      setReload((n) => n + 1);
    }
  }

  // Until the first load, and the reload after a move, have answered, a row may
  // offer what is no longer possible.
  const waiting = sending || answeredKey !== reload;
  const disabled = !online || offline || waiting;

  return (
    <Screen word="bookings">
      <BackLink href="/worker/">{t("back")}</BackLink>
      <Title>{t("title")}</Title>
      {!online && (
        <Notice tone="offline" role="status" className="mt-5">
          {data ? t("offline") : t("error.network")}
        </Notice>
      )}
      {/* The phone has a network, so no "online" event will ask again: the worker does. */}
      {online && offline && (
        <>
          <Notice tone="offline" role="status" className="mt-5">
            {t("unreachable")}
          </Notice>
          <Button variant="primary" disabled={waiting} onClick={() => setReload((n) => n + 1)} className="mt-4 w-full">
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </>
      )}
      <div aria-live="polite">
        {(sending || (reload > 0 && waiting)) && <p className="mt-4 text-muted">{t("sending")}</p>}
      </div>
      {failure && (
        <Notice tone="danger" role="alert" className="mt-4">
          {t(`error.${failure}`)}
        </Notice>
      )}
      {data === undefined && <Loading inline />}
      {data?.length === 0 && <p className="mt-5 text-muted">{t("empty")}</p>}
      <ul className="mt-5 grid gap-4">
        {data?.map((booking) => {
          const early = booking.status === "CONFIRMED" && todayInIndia() < booking.scheduledDate;
          return (
            <Card as="li" key={booking.id} className="grid gap-3">
              <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1.5">
                <div className="min-w-0">
                  <strong className="block font-display text-lg leading-snug font-bold">{booking.customerName}</strong>
                  <p className="text-muted">{booking.skillName}</p>
                </div>
                <Badge tone={TONES[booking.status]}>{t(`status.${booking.status}`)}</Badge>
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
                  })}
                </p>
              )}
              {early && <Notice tone="waiting">{t("notYet", { date: date(booking.scheduledDate) })}</Notice>}
              {asking?.id === booking.id ? (
                <section
                  role="group"
                  aria-label={t(`confirm.${asking.next}`)}
                  className="grid gap-3 rounded-md border-2 border-ink p-4"
                >
                  <p className="font-semibold">{t(`confirm.${asking.next}`)}</p>
                  <div className="grid grid-cols-2 gap-3">
                    <Button variant="primary" disabled={disabled} onClick={() => void move(asking)}>
                      {t("yes")}
                    </Button>
                    <Button variant="secondary" onClick={() => setAsking(null)}>
                      {t("no")}
                    </Button>
                  </div>
                </section>
              ) : (
                ACTIONS[booking.status].length > 0 && (
                  <div className="flex flex-wrap gap-3">
                    {ACTIONS[booking.status].map(({ label, next }, i) => (
                      <Button
                        key={next}
                        variant={i === 0 && next !== "CANCELLED" ? "primary" : "secondary"}
                        className="flex-1"
                        disabled={disabled || (next === "IN_PROGRESS" && early)}
                        onClick={() => {
                          setFailure(null);
                          setAsking({ id: booking.id, next });
                        }}
                      >
                        {t(label)}
                      </Button>
                    ))}
                  </div>
                )
              )}
              {/* Like the address, gone once the job is over: the customer keeps the thread. */}
              {TALKING.includes(booking.status) && (
                <Button
                  variant="secondary"
                  className="sm:justify-self-start"
                  aria-expanded={talking === booking.id}
                  onClick={() => setTalking(talking === booking.id ? null : booking.id)}
                >
                  <ChatIcon className="size-5 shrink-0" />
                  {tMessages(talking === booking.id ? "hide" : "show")}
                </Button>
              )}
              {talking === booking.id && TALKING.includes(booking.status) && (
                <BookingThread client={messages} bookingId={booking.id} open />
              )}
            </Card>
          );
        })}
      </ul>
    </Screen>
  );
}
