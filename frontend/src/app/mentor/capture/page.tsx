"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { OfflineNote } from "@/components/OfflineNote";
import { useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import type { MyProfile, PilotWorker } from "@/lib/api/types";
import { useServices, useStoredSession } from "@/lib/services";
import { loadTaskCatalogue, type TaskCatalogue } from "@/lib/tasks";
import { useSaved } from "@/lib/useSaved";

export default function AssistedCapturePage() {
  return (
    <RequireRole role="MENTOR">
      <AppHeader />
      <AssistedCapture />
    </RequireRole>
  );
}

function AssistedCapture() {
  const session = useStoredSession();
  return session ? <Capture userId={session.userId} /> : <Loading />;
}

/** A mentor photographs a worker's work. Like the worker's own capture, it can be saved with no network. */
function Capture({ userId }: { userId: number }) {
  const t = useTranslations("mentor");
  const tCapture = useTranslations("capture");
  const tCommon = useTranslations("common");
  const router = useRouter();
  const { api } = useServices();
  useOutbox(userId);
  const [attempt, setAttempt] = useState(0);
  const workers = useSaved<PilotWorker[]>(userId, "/api/v1/pilot/workers", attempt);
  const profile = useSaved<MyProfile>(userId, "/api/v1/me/profile", attempt);
  const [catalogue, setCatalogue] = useState<TaskCatalogue | null>();
  const [worker, setWorker] = useState<PilotWorker | null>(null);

  // Fetched while there is a network, so that saving without one still lands there.
  useEffect(() => router.prefetch("/mentor/"), [router]);

  useEffect(() => {
    let current = true;
    loadTaskCatalogue(api).then((loaded) => {
      if (current) setCatalogue(loaded);
    });
    return () => {
      current = false;
    };
  }, [api, attempt]);

  function content() {
    if (workers.data === undefined || profile.data === undefined || catalogue === undefined) {
      return <p role="status">{tCommon("loading")}</p>;
    }
    if (workers.data === null || profile.data === null || catalogue === null) {
      return (
        <>
          <p role="alert">
            <span aria-hidden="true">📵</span>{" "}
            {workers.data === null ? t("noWorkerList") : profile.data === null ? t("loadFailed") : tCapture("noTasks")}
          </p>
          <button type="button" onClick={() => setAttempt((n) => n + 1)}>
            <span aria-hidden="true">🔁</span> {t("retry")}
          </button>
        </>
      );
    }
    if (!worker) {
      if (workers.data.length === 0) return <p>{t("noWorkers")}</p>;
      return (
        <>
          <OfflineNote {...workers} />
          <h2>{t("pickWorker")}</h2>
          <div className="tiles">
            {workers.data.map((each) => (
              <button key={each.workerProfileId} type="button" onClick={() => setWorker(each)}>
                <span aria-hidden="true">👷</span> {each.name}
                <small>{each.district}</small>
              </button>
            ))}
          </div>
        </>
      );
    }
    // Only the mentor's own trade: they can't judge, or demonstrate, another's.
    const { tradeId } = profile.data;
    const tasks = catalogue.tasks.filter((task) => task.tradeId === tradeId);
    return (
      <>
        <p>
          <strong>{t("forWorker", { name: worker.name })}</strong>
        </p>
        <button type="button" onClick={() => setWorker(null)}>
          <span aria-hidden="true">👥</span> {t("changeWorker")}
        </button>
        {tasks.length === 0 ? (
          <p>{tCapture("emptyTasks")}</p>
        ) : (
          <CaptureFlow
            // One worker's photos never carry over to the next.
            key={worker.workerProfileId}
            ownerUserId={userId}
            workerProfileId={worker.workerProfileId}
            trades={catalogue.trades}
            tasks={tasks}
            onDone={() => router.replace("/mentor/")}
          />
        )}
      </>
    );
  }

  return (
    <main>
      <Link href="/mentor/" className="button">
        <span aria-hidden="true">⬅️</span> {t("back")}
      </Link>
      <h1>{t("capture")}</h1>
      {content()}
    </main>
  );
}
