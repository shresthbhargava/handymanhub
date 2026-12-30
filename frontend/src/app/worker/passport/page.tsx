"use client";

import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { MyPassport, PassportsOff } from "@/components/MyPassport";
import { RequireRole } from "@/components/RequireRole";
import { passportsEnabled } from "@/lib/passport/enabled";
import { useStoredSession } from "@/lib/services";

/** The worker's skill passport, as a QR code anyone can check on /verify/. */
export default function MyPassportPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      {passportsEnabled() ? <Passport /> : <PassportsOff />}
    </RequireRole>
  );
}

function Passport() {
  const session = useStoredSession();
  return session ? <MyPassport session={session} /> : <Loading />;
}
