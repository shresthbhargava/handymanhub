"use client";

import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { useLocale } from "@/i18n/I18nProvider";
import { ApiError } from "@/lib/api/errors";
import type { AttachableBookingDto } from "@/lib/api/types";
import { useServices } from "@/lib/services";
import { Button } from "./ui/Button";
import { ChevronLeftIcon, RetryIcon, ToolboxIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";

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
        <Button variant="quiet" size="compact" onClick={() => setBooking(null)} className="-ms-3 mt-4">
          <ChevronLeftIcon className="size-5 shrink-0" />
          {t("changeJob")}
        </Button>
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

  if (bookings === undefined) return <Loading inline />;
  if (bookings === "notCovered") {
    return (
      <Notice tone="danger" role="alert" className="mt-5">
        {tError("BOOKING_CONSENT_NOT_COVERED")}
      </Notice>
    );
  }
  if (bookings === null) {
    return (
      <>
        <Notice tone="offline" role="alert" className="mt-5">
          {t("loadFailed")}
        </Notice>
        <Button
          variant="secondary"
          className="mt-4"
          onClick={() => {
            setBookings(undefined);
            setAttempt((n) => n + 1);
          }}
        >
          <RetryIcon className="size-5 shrink-0" />
          {t("retry")}
        </Button>
      </>
    );
  }
  if (bookings.length === 0) return <p className="mt-5 text-muted">{t("empty")}</p>;

  return (
    <>
      <h2 className="mt-6 text-lg font-bold">{t("pickJob")}</h2>
      <div className="mt-3 grid gap-3 sm:grid-cols-2">
        {bookings.map((each) => (
          <button
            key={each.id}
            type="button"
            onClick={() => setBooking(each)}
            className="group flex min-h-24 items-start gap-3 rounded-lg border-2 border-line bg-surface p-4 text-start text-ink hover:border-ink"
          >
            <ToolboxIcon className="mt-1 size-6 shrink-0 text-muted group-hover:text-ink" />
            <span className="grid gap-0.5">
              <span className="font-display text-lg leading-tight font-bold">{each.skillName}</span>
              <span className="text-muted">{locale === "hi" ? each.trade.nameHi : each.trade.nameEn}</span>
              <span className="text-sm text-muted">
                {t("date", { date: format.format(new Date(each.scheduledDate)) })}
              </span>
            </span>
          </button>
        ))}
      </div>
    </>
  );
}
