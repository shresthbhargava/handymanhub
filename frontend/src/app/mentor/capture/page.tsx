"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { OfflineNote } from "@/components/OfflineNote";
import { useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { Button } from "@/components/ui/Button";
import { HelmetIcon, RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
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
      return <Loading inline />;
    }
    if (workers.data === null || profile.data === null || catalogue === null) {
      return (
        <>
          <Notice tone="offline" role="alert" className="mt-5">
            {workers.data === null ? t("noWorkerList") : profile.data === null ? t("loadFailed") : tCapture("noTasks")}
          </Notice>
          <Button variant="secondary" className="mt-4" onClick={() => setAttempt((n) => n + 1)}>
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </>
      );
    }
    if (!worker) {
      if (workers.data.length === 0) return <p className="mt-5 text-muted">{t("noWorkers")}</p>;
      return (
        <>
          <OfflineNote {...workers} />
          <h2 className="mt-6 text-lg font-bold">{t("pickWorker")}</h2>
          <div className="mt-3 grid gap-3 sm:grid-cols-2">
            {workers.data.map((each) => (
              <button
                key={each.workerProfileId}
                type="button"
                onClick={() => setWorker(each)}
                className="group flex min-h-16 items-center gap-3 rounded-lg border-2 border-line bg-surface p-3 text-start text-ink hover:border-ink"
              >
                <span className="grid size-11 shrink-0 place-items-center rounded-md bg-ink/6 group-hover:bg-accent group-hover:text-on-accent">
                  <HelmetIcon className="size-6" />
                </span>
                <span className="grid min-w-0">
                  <span className="font-display text-lg leading-snug font-bold">{each.name}</span>
                  <span className="text-sm text-muted">{each.district}</span>
                </span>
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
        <div className="mt-5 flex flex-wrap items-center justify-between gap-x-4 gap-y-1 rounded-md bg-ink/6 py-1 ps-3 pe-1">
          <p className="flex items-center gap-2 font-semibold">
            <HelmetIcon className="size-5 shrink-0" />
            {t("forWorker", { name: worker.name })}
          </p>
          <Button variant="quiet" size="compact" onClick={() => setWorker(null)}>
            {t("changeWorker")}
          </Button>
        </div>
        {tasks.length === 0 ? (
          <p className="mt-5 text-muted">{tCapture("emptyTasks")}</p>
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
    <Screen word="capture">
      <BackLink href="/mentor/">{t("back")}</BackLink>
      <Title>{t("capture")}</Title>
      {content()}
    </Screen>
  );
}
