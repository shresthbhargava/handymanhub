"use client";

import Link from "next/link";
import { compactButtonClass } from "@/components/ui/Button";
import { AlertIcon, RetryIcon } from "@/components/ui/icons";
import type { CustomerBooking } from "@/lib/api/customer";
import { useAccountMessages } from "./useAccountMessages";

/**
 * On one of the customer's bookings: book the same worker and trade again once
 * it is over, and report a problem with it.
 */
export function BookingLinks({ booking }: { booking: CustomerBooking }) {
  const { m } = useAccountMessages();
  const over = booking.status === "COMPLETED" || booking.status === "CANCELLED";
  return (
    <div className="flex flex-wrap gap-3">
      {over && booking.workerId != null && (
        <Link
          href={`/customer/book/?worker=${booking.workerId}&skill=${booking.skillId}`}
          className={compactButtonClass("secondary")}
        >
          <RetryIcon className="size-5 shrink-0" />
          {m.links.bookAgain}
        </Link>
      )}
      <Link href={`/customer/help/?booking=${booking.id}#report`} className={compactButtonClass("quiet")}>
        <AlertIcon className="size-5 shrink-0" />
        {m.links.report}
      </Link>
    </div>
  );
}
