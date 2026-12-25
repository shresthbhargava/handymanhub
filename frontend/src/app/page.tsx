"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { ROLE_HOME, useStoredSession } from "@/lib/services";

/** Sends each visitor to where they belong. Only customers stay here. */
export default function Home() {
  const t = useTranslations("common");
  const router = useRouter();
  const session = useStoredSession();

  useEffect(() => {
    if (session === undefined) return;
    if (!session) router.replace("/login/");
    else if (session.role !== "CUSTOMER") router.replace(ROLE_HOME[session.role]);
  }, [session, router]);

  if (session?.role !== "CUSTOMER") return <Loading />;
  return (
    <>
      <AppHeader />
      <main>
        <h1>{t("appName")}</h1>
        <p>{t("customerLater")}</p>
      </main>
    </>
  );
}
