"use client";

import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { useLocale } from "@/i18n/I18nProvider";
import { ApiError } from "@/lib/api/errors";
import type { AttachableBookingDto } from "@/lib/api/types";
import { useServices } from "@/lib/services";

const isNotCovered = (e: unknown) =>
  e instanceof ApiError &&
  e.status === 409 &&
  (e.body as { message?: unknown } | null)?.message === "consentDoesNotCoverBookingPhotos";

/**
 * Pick a finished job, then photograph it as any other work. The list needs the
 * network; once a job is picked, the capture itself does not.
 */
export function BookingPhotos({ ownerUserId, onDone }: { ownerUserId: number; onDone: () => void }) {
  const t = useTranslations("jobPhotos");
  // The outbox's words for the same refusal, met while sending.
  const tError = useTranslations("outbox.errors");
  const { locale } = useLocale();
  const { api, outbox } = useServices();
  // A date with no time: read and written as UTC, so no time zone moves it.
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "UTC" });
  // undefined while loading; null when it could not be loaded; "notCovered" when
  // the worker's consent does not cover photos of booked jobs.
  const [bookings, setBookings] = useState<AttachableBookingDto[] | null | "notCovered">();
  const [booking, setBooking] = useState<AttachableBookingDto | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let current = true;
    const offered = api.request<AttachableBookingDto[]>("GET", "/api/v1/me/bookings/attachable", undefined, {
      asUser: ownerUserId,
      timeoutMs: 30_000,
    });
    // A job whose photos are still on this phone is offered by the server until
    // they arrive; choosing it again could only be refused.
    const queued = outbox.list(ownerUserId).catch(() => []);
    Promise.all([offered, queued]).then(
      ([list, items]) => {
        const taken = new Set(items.filter((item) => item.stage !== "FAILED").map((item) => item.bookingId));
        if (current) setBookings(list.filter((each) => !taken.has(each.id)));
      },
      (e) => {
        console.warn("Could not load the finished jobs", e);
        if (current) setBookings(isNotCovered(e) ? "notCovered" : null);
      },
    );
    return () => {
      current = false;
    };
  }, [api, outbox, ownerUserId, attempt]);

  if (booking) {
    return (
      <>
        <button type="button" onClick={() => setBooking(null)}>
          <span aria-hidden="true">↩️</span> {t("changeJob")}
        </button>
        <CaptureFlow
          key={booking.id}
          ownerUserId={ownerUserId}
          bookingId={booking.id}
          trades={[booking.trade]}
          tasks={booking.tasks}
          onDone={onDone}
        />
      </>
    );
  }

  if (bookings === undefined) return <Loading />;
  if (bookings === "notCovered") {
    return (
      <p role="alert">
        <span aria-hidden="true">⚠️</span> {tError("BOOKING_CONSENT_NOT_COVERED")}
      </p>
    );
  }
  if (bookings === null) {
    return (
      <>
        <p role="alert">
          <span aria-hidden="true">📵</span> {t("loadFailed")}
        </p>
        <button
          type="button"
          onClick={() => {
            setBookings(undefined);
            setAttempt((n) => n + 1);
          }}
        >
          <span aria-hidden="true">🔁</span> {t("retry")}
        </button>
      </>
    );
  }
  if (bookings.length === 0) return <p>{t("empty")}</p>;

  return (
    <>
      <h2>{t("pickJob")}</h2>
      <div className="tiles">
        {bookings.map((each) => (
          <button key={each.id} type="button" onClick={() => setBooking(each)}>
            <span aria-hidden="true">🧰</span> {each.skillName}
            <br />
            {locale === "hi" ? each.trade.nameHi : each.trade.nameEn}
            <br />
            {t("date", { date: format.format(new Date(each.scheduledDate)) })}
          </button>
        ))}
      </div>
    </>
  );
}
