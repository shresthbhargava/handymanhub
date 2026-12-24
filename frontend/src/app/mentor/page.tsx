"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { OutboxStatus, useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { useLocale } from "@/i18n/I18nProvider";
import type { QueueItemDto } from "@/lib/api/types";
import { fetchQueue, onNotice, takeNotice, type Notice } from "@/lib/review";
import { useServices, useStoredSession } from "@/lib/services";
import { loadTaskCatalogue, type CatalogueTask } from "@/lib/tasks";
import { useDateTime } from "@/lib/useDateTime";

export default function MentorPage() {
  return (
    <RequireRole role="MENTOR">
      <AppHeader />
      <MentorHome />
    </RequireRole>
  );
}

function MentorHome() {
  const session = useStoredSession();
  return session ? <Home userId={session.userId} /> : <Loading />;
}

function Home({ userId }: { userId: number }) {
  const t = useTranslations("mentor");
  const tHome = useTranslations("home");
  const tResults = useTranslations("results");
  const { locale } = useLocale();
  const { api } = useServices();
  const { items: unsent, activeId } = useOutbox(userId);
  const [tasks, setTasks] = useState<CatalogueTask[]>([]);
  const [notice, setShown] = useState<Notice | null>(null);

  // Shown once. A send left behind on the review screen may report only later.
  useEffect(() => {
    const show = () => {
      const next = takeNotice(userId);
      if (next) setShown(next);
    };
    const unsubscribe = onNotice(show);
    show();
    return unsubscribe;
  }, [userId]);

  useEffect(() => {
    let current = true;
    loadTaskCatalogue(api).then((catalogue) => {
      if (current && catalogue) setTasks(catalogue.tasks);
    });
    return () => {
      current = false;
    };
  }, [api]);

  function taskName(taskId: number) {
    const task = tasks.find((each) => each.id === taskId);
    if (!task) return tResults("unknownTask");
    return locale === "hi" ? task.nameHi : task.nameEn;
  }

  return (
    <main>
      {notice && (
        <p role="status">
          <span aria-hidden="true">ℹ️</span> {t(`notices.${notice}`)}
        </p>
      )}
      <Link href="/mentor/capture/" className="button primary">
        <span aria-hidden="true">📷</span> {t("capture")}
      </Link>
      <section aria-labelledby="queue-title">
        <h1 id="queue-title">{tHome("mentor")}</h1>
        <Queue userId={userId} />
      </section>
      {unsent && <OutboxStatus items={unsent} activeId={activeId} taskName={taskName} />}
    </main>
  );
}

/** Online only: what is waiting can change at any time. */
function Queue({ userId }: { userId: number }) {
  const t = useTranslations("mentor");
  const tCommon = useTranslations("common");
  const { locale } = useLocale();
  const { api } = useServices();
  const dateTime = useDateTime();
  // undefined while loading; null when it couldn't be loaded.
  const [queue, setQueue] = useState<QueueItemDto[] | null>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let current = true;
    fetchQueue(api, userId).then(
      (items) => current && setQueue(items),
      (e) => {
        console.warn("Could not load the queue", e);
        if (current) setQueue(null);
      },
    );
    return () => {
      current = false;
    };
  }, [api, userId, attempt]);

  if (queue === undefined) return <p role="status">{tCommon("loading")}</p>;
  if (queue === null) {
    return (
      <>
        <p role="alert">
          <span aria-hidden="true">📵</span> {t("queueOffline")}
        </p>
        <button
          type="button"
          onClick={() => {
            setQueue(undefined);
            setAttempt((n) => n + 1);
          }}
        >
          <span aria-hidden="true">🔁</span> {t("retry")}
        </button>
      </>
    );
  }
  if (queue.length === 0) return <p>{t("queueEmpty")}</p>;
  return (
    <ul className="rows">
      {queue.map((item) => (
        <li key={item.evidenceId}>
          <Link href={`/mentor/review/?id=${item.evidenceId}`} className="row">
            <span aria-hidden="true">🔎</span>
            <span>
              <strong>{locale === "hi" ? item.task.nameHi : item.task.nameEn}</strong>
              {item.captureMode === "ASSISTED" && (
                <span className="badge">
                  <span aria-hidden="true">🤝</span> {t("assisted")}
                </span>
              )}
              {item.overdue && (
                <span className="badge overdue">
                  <span aria-hidden="true">⏰</span> {t("overdue")}
                </span>
              )}
              <span className="when">{t("due", { time: dateTime(item.dueAt) })}</span>
            </span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
