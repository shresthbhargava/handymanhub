"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { useServices, useStoredSession } from "@/lib/services";
import { loadTaskCatalogue, type TaskCatalogue } from "@/lib/tasks";

export default function CapturePage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <Capture />
    </RequireRole>
  );
}

function Capture() {
  const t = useTranslations("capture");
  const router = useRouter();
  const { api } = useServices();
  const session = useStoredSession();
  // undefined while loading; null when there is no network and nothing saved.
  const [catalogue, setCatalogue] = useState<TaskCatalogue | null>();
  const [attempt, setAttempt] = useState(0);

  // Fetched while there is a network, so that saving without one still lands there.
  useEffect(() => router.prefetch("/worker/"), [router]);

  useEffect(() => {
    let current = true;
    loadTaskCatalogue(api).then((loaded) => {
      if (current) setCatalogue(loaded);
    });
    return () => {
      current = false;
    };
  }, [api, attempt]);

  if (!session || catalogue === undefined) return <Loading />;

  return (
    <main>
      <h1>{t("title")}</h1>
      {catalogue === null ? (
        <>
          <p role="alert">{t("noTasks")}</p>
          <button
            type="button"
            onClick={() => {
              setCatalogue(undefined);
              setAttempt((n) => n + 1);
            }}
          >
            <span aria-hidden="true">🔁</span> {t("retry")}
          </button>
        </>
      ) : catalogue.tasks.length === 0 ? (
        <p>{t("emptyTasks")}</p>
      ) : (
        <CaptureFlow
          ownerUserId={session.userId}
          trades={catalogue.trades}
          tasks={catalogue.tasks}
          onDone={() => router.replace("/worker/")}
        />
      )}
    </main>
  );
}
