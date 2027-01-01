"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { OutboxStatus, useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { Button, buttonClass } from "@/components/ui/Button";
import { CameraIcon, ClockIcon, PeopleIcon, RetryIcon, SearchIcon } from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { ROWS, Screen, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import type { QueueItemDto } from "@/lib/api/types";
import { fetchQueue, onNotice, takeNotice, type Notice as ReviewNotice } from "@/lib/review";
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
  const [notice, setShown] = useState<ReviewNotice | null>(null);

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
    <Screen word="mentor">
      {/* In the dark band; it still names the queue's section below. */}
      <Title id="queue-title">{tHome("mentor")}</Title>
      {notice && (
        <Notice tone={notice === "sent" ? "ok" : "info"} role="status" className="mb-4">
          {t(`notices.${notice}`)}
        </Notice>
      )}
      <section aria-labelledby="queue-title">
        <Queue userId={userId} />
      </section>
      <Link href="/mentor/capture/" className={`${buttonClass("secondary")} mt-8 w-full gap-3`}>
        <CameraIcon className="size-6 shrink-0" />
        {t("capture")}
      </Link>
      {unsent && <OutboxStatus items={unsent} activeId={activeId} taskName={taskName} />}
    </Screen>
  );
}

/** Online only: what is waiting can change at any time. */
function Queue({ userId }: { userId: number }) {
  const t = useTranslations("mentor");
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

  if (queue === undefined) return <Loading inline />;
  if (queue === null) {
    return (
      <>
        <Notice tone="offline" role="alert" className="mt-5">
          {t("queueOffline")}
        </Notice>
        <Button
          variant="secondary"
          className="mt-4"
          onClick={() => {
            setQueue(undefined);
            setAttempt((n) => n + 1);
          }}
        >
          <RetryIcon className="size-5 shrink-0" />
          {t("retry")}
        </Button>
      </>
    );
  }
  if (queue.length === 0)
    return (
      <Notice tone="ok" className="mt-5">
        {t("queueEmpty")}
      </Notice>
    );
  return (
    <ul className={`mt-5 ${ROWS}`}>
      {queue.map((item) => (
        <li key={item.evidenceId}>
          <Link
            href={`/mentor/review/?id=${item.evidenceId}`}
            className="group flex min-h-16 items-center gap-4 py-3 text-ink no-underline"
          >
            <span
              className={
                "grid size-11 shrink-0 place-items-center rounded-md group-hover:bg-accent group-hover:text-on-accent " +
                (item.overdue ? "bg-danger/12 text-danger" : "bg-ink/6 text-ink")
              }
            >
              {item.overdue ? <ClockIcon className="size-6" /> : <SearchIcon className="size-6" />}
            </span>
            <span className="grid min-w-0 flex-1 gap-1">
              <strong className="font-display text-lg leading-snug font-bold group-hover:underline group-hover:underline-offset-4">
                {locale === "hi" ? item.task.nameHi : item.task.nameEn}
              </strong>
              <span className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted">
                {item.overdue && <Badge tone="danger">{t("overdue")}</Badge>}
                {item.captureMode === "ASSISTED" && (
                  <Badge tone="neutral">
                    <PeopleIcon className="size-4 shrink-0" />
                    {t("assisted")}
                  </Badge>
                )}
                <span>{t("due", { time: dateTime(item.dueAt) })}</span>
              </span>
            </span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
