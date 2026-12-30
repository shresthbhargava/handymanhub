"use client";

import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { MyBookings } from "@/components/MyBookings";
import { RequireRole } from "@/components/RequireRole";
import { useStoredSession } from "@/lib/services";

/** The worker's own jobs: accept or decline, start and complete. */
export default function MyBookingsPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <Bookings />
    </RequireRole>
  );
}

function Bookings() {
  const session = useStoredSession();
  return session ? <MyBookings userId={session.userId} /> : <Loading />;
}
