"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect } from "react";
import { AppHeader } from "@/components/AppHeader";
import { BookingPhotos } from "@/components/BookingPhotos";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
import { useStoredSession } from "@/lib/services";

/** Photos of a finished job (spec 4.7). */
export default function JobPhotosPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <JobPhotos />
    </RequireRole>
  );
}

function JobPhotos() {
  const t = useTranslations("jobPhotos");
  const router = useRouter();
  const session = useStoredSession();

  // Fetched while there is a network, so that saving without one still lands there.
  useEffect(() => router.prefetch("/worker/"), [router]);

  if (!session) return <Loading />;

  return (
    <Screen word="jobPhotos">
      <BackLink href="/worker/">{t("back")}</BackLink>
      <Title>{t("title")}</Title>
      <BookingPhotos ownerUserId={session.userId} onDone={() => router.replace("/worker/")} />
    </Screen>
  );
}
