"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { fill, useAccountMessages } from "@/components/account/useAccountMessages";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { Button, TOGGLE } from "@/components/ui/Button";
import { INPUT } from "@/components/ui/Field";
import { RetryIcon } from "@/components/ui/icons";
import { Badge, Notice, type BadgeTone } from "@/components/ui/Notice";
import { BackLink, ROW, ROWS, Screen, Title } from "@/components/ui/Screen";
import { adminProblemsApi, PROBLEM_STATUSES, type AdminProblem, type ProblemStatus } from "@/lib/api/account";
import { useServices, useStoredSession } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";

const TONES: Record<ProblemStatus, BadgeTone> = { OPEN: "new", REVIEWING: "neutral", RESOLVED: "ok" };

/** Problems customers reported: filter by status, and move one on. Online only: it holds what people wrote. */
export default function AdminProblemsPage() {
  const session = useStoredSession();
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      {session ? <Problems userId={session.userId} /> : <Loading />}
    </RequireRole>
  );
}

function Problems({ userId }: { userId: number }) {
  const { m } = useAccountMessages();
  const t = m.admin;
  const tStatus = m.report.status;
  const { api } = useServices();
  const client = useMemo(() => adminProblemsApi(api, userId), [api, userId]);
  const format = useDateTime();
  const [filter, setFilter] = useState<ProblemStatus | null>("OPEN");
  const [list, setList] = useState<{ filter: ProblemStatus | null; rows: AdminProblem[] | null } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [moving, setMoving] = useState<number | null>(null);
  const [note, setNote] = useState<{ id: number; ok: boolean } | null>(null);

  useEffect(() => {
    let current = true;
    client.list(filter).then(
      (rows) => current && setList({ filter, rows }),
      (e) => {
        console.warn("Could not load the problem reports", e);
        if (current) setList({ filter, rows: null });
      },
    );
    return () => {
      current = false;
    };
  }, [client, filter, attempt]);
  const retry = useCallback(() => setAttempt((n) => n + 1), []);

  async function move(report: AdminProblem, status: ProblemStatus) {
    setMoving(report.id);
    setNote(null);
    try {
      const moved = await client.move(report.id, status);
      setList((shown) =>
        shown && shown.rows ? { ...shown, rows: shown.rows.map((row) => (row.id === moved.id ? moved : row)) } : shown,
      );
      setNote({ id: report.id, ok: true });
    } catch (e) {
      console.warn(`Could not move problem report ${report.id}`, e);
      setNote({ id: report.id, ok: false });
    } finally {
      setMoving(null);
    }
  }

  const shown = list?.filter === filter ? list.rows : undefined;
  return (
    <Screen word="admin" wide>
      <BackLink href="/admin/">{t.back}</BackLink>
      <Title>{t.title}</Title>
      <div role="group" aria-label={t.filter} className="flex flex-wrap gap-2">
        {([null, ...PROBLEM_STATUSES] as const).map((each) => (
          <button
            key={each ?? "all"}
            type="button"
            className={`${TOGGLE} px-4`}
            aria-pressed={filter === each}
            onClick={() => setFilter(each)}
          >
            {each ? tStatus[each] : t.all}
          </button>
        ))}
      </div>
      {shown === undefined ? (
        <Loading inline />
      ) : shown === null ? (
        <div className="mt-5 grid justify-items-start gap-4">
          <Notice tone="offline" role="alert">
            {t.failed}
          </Notice>
          <Button variant="secondary" onClick={retry}>
            <RetryIcon className="size-5 shrink-0" />
            {t.retry}
          </Button>
        </div>
      ) : shown.length === 0 ? (
        <p className="mt-5 text-muted">{t.empty}</p>
      ) : (
        <ul className={`mt-5 ${ROWS}`}>
          {shown.map((report) => (
            <li key={report.id} className={`${ROW} grid gap-2`}>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <strong className="font-display text-lg font-bold">{m.report.categories[report.category]}</strong>
                <Badge tone={TONES[report.status]}>{tStatus[report.status]}</Badge>
              </div>
              <p className="text-sm text-muted">
                {report.customerName ? fill(t.from, { name: report.customerName }) : null}
                {report.customerName ? " · " : null}
                {report.bookingId == null
                  ? t.noBooking
                  : report.workerName
                    ? fill(t.bookingWith, {
                        id: report.bookingId,
                        worker: report.workerName,
                        trade: report.skillName ?? "",
                      })
                    : fill(t.booking, { id: report.bookingId })}
              </p>
              <p className="max-w-prose whitespace-pre-wrap wrap-break-word">{report.description}</p>
              <p className="text-sm text-muted">{fill(t.sentOn, { date: format(report.createdAt) })}</p>
              <div className="grid max-w-xs gap-1.5">
                <label htmlFor={`problem-${report.id}`} className="text-base font-semibold">
                  {t.move}
                </label>
                <select
                  id={`problem-${report.id}`}
                  className={INPUT}
                  value={report.status}
                  disabled={moving === report.id}
                  onChange={(event) => void move(report, event.target.value as ProblemStatus)}
                >
                  {PROBLEM_STATUSES.map((each) => (
                    <option key={each} value={each}>
                      {tStatus[each]}
                    </option>
                  ))}
                </select>
              </div>
              {note?.id === report.id && (
                <Notice tone={note.ok ? "ok" : "danger"} role={note.ok ? "status" : "alert"}>
                  {note.ok ? t.moved : t.moveFailed}
                </Notice>
              )}
            </li>
          ))}
        </ul>
      )}
    </Screen>
  );
}
