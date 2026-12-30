"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import { classify } from "@/lib/api/errors";
import type { BookingStatus, MyBookingDto } from "@/lib/api/types";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";
import { useSaved } from "@/lib/useSaved";
import { Loading } from "./Loading";

const PATH = "/api/v1/me/bookings";

const ICONS: Record<BookingStatus, string> = {
  PENDING: "🆕",
  CONFIRMED: "👍",
  IN_PROGRESS: "🔧",
  COMPLETED: "✅",
  CANCELLED: "🚫",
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
  const { locale } = useLocale();
  const { api, session } = useServices();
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
        .keepSaved(userId, PATH, data?.map((each) => (each.id === id ? moved : each)))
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
    <main>
      <Link href="/worker/" className="button">
        <span aria-hidden="true">🏠</span> {t("back")}
      </Link>
      <h1>{t("title")}</h1>
      {!online && (
        <p role="status">
          <span aria-hidden="true">📵</span> {data ? t("offline") : t("error.network")}
        </p>
      )}
      {/* The phone has a network, so no "online" event will ask again: the worker does. */}
      {online && offline && (
        <>
          <p role="status">
            <span aria-hidden="true">📵</span> {t("unreachable")}
          </p>
          <button type="button" className="primary" disabled={waiting} onClick={() => setReload((n) => n + 1)}>
            <span aria-hidden="true">🔁</span> {t("retry")}
          </button>
        </>
      )}
      <div aria-live="polite">{(sending || (reload > 0 && waiting)) && <p>{t("sending")}</p>}</div>
      {failure && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span> {t(`error.${failure}`)}
        </p>
      )}
      {data === undefined && <Loading />}
      {data?.length === 0 && <p>{t("empty")}</p>}
      <ul className="rows">
        {data?.map((booking) => {
          const early = booking.status === "CONFIRMED" && todayInIndia() < booking.scheduledDate;
          return (
            <li key={booking.id} className="booking">
              <strong>{booking.customerName}</strong>
              <p>{booking.skillName}</p>
              <p>{t("scheduled", { date: date(booking.scheduledDate) })}</p>
              <p>{t("days", { count: booking.durationDays })}</p>
              {booking.address && <p>{booking.address}</p>}
              {booking.notes && <p className="notes">{booking.notes}</p>}
              <p>
                <span aria-hidden="true">{ICONS[booking.status]}</span> <span>{t(`status.${booking.status}`)}</span>
              </p>
              {early && <p>{t("notYet", { date: date(booking.scheduledDate) })}</p>}
              {asking?.id === booking.id ? (
                <section role="group" aria-label={t(`confirm.${asking.next}`)}>
                  <p>{t(`confirm.${asking.next}`)}</p>
                  <button type="button" className="primary" disabled={disabled} onClick={() => void move(asking)}>
                    {t("yes")}
                  </button>
                  <button type="button" onClick={() => setAsking(null)}>
                    {t("no")}
                  </button>
                </section>
              ) : (
                ACTIONS[booking.status].map(({ label, next }) => (
                  <button
                    key={next}
                    type="button"
                    disabled={disabled || (next === "IN_PROGRESS" && early)}
                    onClick={() => {
                      setFailure(null);
                      setAsking({ id: booking.id, next });
                    }}
                  >
                    {t(label)}
                  </button>
                ))
              )}
            </li>
          );
        })}
      </ul>
    </main>
  );
}
