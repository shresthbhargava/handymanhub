"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { CaptureFlow } from "@/components/CaptureFlow";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { Button } from "@/components/ui/Button";
import { RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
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
  const tCommon = useTranslations("common");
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
    <Screen word="capture">
      <BackLink href="/worker/">{tCommon("backHome")}</BackLink>
      <Title>{t("title")}</Title>
      {catalogue === null ? (
        <>
          <Notice tone="offline" role="alert" className="mt-5">
            {t("noTasks")}
          </Notice>
          <Button
            variant="secondary"
            className="mt-4"
            onClick={() => {
              setCatalogue(undefined);
              setAttempt((n) => n + 1);
            }}
          >
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </>
      ) : catalogue.tasks.length === 0 ? (
        <p className="mt-5 text-muted">{t("emptyTasks")}</p>
      ) : (
        <CaptureFlow
          ownerUserId={session.userId}
          trades={catalogue.trades}
          tasks={catalogue.tasks}
          onDone={() => router.replace("/worker/")}
        />
      )}
    </Screen>
  );
}
