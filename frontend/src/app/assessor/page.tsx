"use client";

import { useTranslations } from "next-intl";
import { useEffect, useId, useRef, useState, type FormEvent } from "react";
import { AppHeader } from "@/components/AppHeader";
import { FIELD, LABEL, PLAIN_FIELDSET } from "@/components/admin/fields";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { useOnline } from "@/components/admin/useOnline";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { Button } from "@/components/ui/Button";
import { INPUT } from "@/components/ui/Field";
import { RetryIcon, SaveIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { ROW, ROWS, Screen, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import type { PilotWorker, PracticalTestDto, PracticalTestListDto } from "@/lib/api/types";
import {
  checkPracticalTest,
  localMinute,
  newestFirst,
  NOTES_MAX,
  practicalProblemsFrom,
  type AssessorProblem,
} from "@/lib/practicalTest";
import { useServices, useStoredSession } from "@/lib/services";
import { loadTaskCatalogue, type TaskCatalogue } from "@/lib/tasks";
import { useDateTime } from "@/lib/useDateTime";

// Blind by design (spec §2): this page shows, and asks the server for, nothing
// of the worker's competency. Its only reads are the worker list, the task list,
// each trade's current practical-test list and the practical tests themselves.

export default function AssessorPage() {
  return (
    <RequireRole role="ASSESSOR">
      <AppHeader />
      <AssessorScreen />
    </RequireRole>
  );
}

function AssessorScreen() {
  const session = useStoredSession();
  return session ? <PracticalTests userId={session.userId} /> : <Loading />;
}

type Named = { nameEn: string; nameHi: string };

function useName() {
  const { locale } = useLocale();
  return (thing: Named) => (locale === "hi" ? thing.nameHi : thing.nameEn);
}

/** How a worker is named on this page: with district and id, so namesakes differ. */
function useWorkerLabel() {
  const t = useTranslations("assessor");
  return (worker: PilotWorker) =>
    t("workerOption", { name: worker.name, district: worker.district, id: String(worker.workerProfileId) });
}

function PracticalTests({ userId }: { userId: number }) {
  const t = useTranslations("assessor");
  const tHome = useTranslations("home");
  const { api } = useServices();
  // Online only: the list is other people's details, and is never kept on the device.
  const workers = useOnline<PilotWorker[]>(userId, "/api/v1/pilot/workers");
  // The tasks that can be tested: each trade's current list. Online only, so a
  // list frozen since is never hidden behind a saved one.
  const lists = useOnline<PracticalTestListDto[]>(userId, "/api/v1/pilot/practical-test-lists/current");
  // Public, and the same for everyone: the saved list is fine.
  const [catalogue, setCatalogue] = useState<TaskCatalogue | null>();
  const [attempt, setAttempt] = useState(0);
  const [workerId, setWorkerId] = useState("");
  const [taskId, setTaskId] = useState("");
  // Bumped after each save, so the list below is asked for again.
  const [recorded, setRecorded] = useState(0);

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
    if (workers.data === null) return <LoadFailed retry={workers.reload} />;
    if (catalogue === null) {
      return <Failed text={t("tasksFailed")} retry={() => setAttempt((n) => n + 1)} />;
    }
    if (lists.data === null) {
      return <Failed text={t("listsFailed")} retry={lists.reload} />;
    }
    if (workers.data === undefined || catalogue === undefined || lists.data === undefined) {
      return <Loading inline />;
    }
    if (workers.data.length === 0) return <p className="mt-5 text-muted">{t("noWorkers")}</p>;
    if (catalogue.tasks.length === 0) return <p className="mt-5 text-muted">{t("emptyTasks")}</p>;
    if (lists.data.length === 0) return <p className="mt-5 text-muted">{t("noList")}</p>;

    const worker = workers.data.find((each) => String(each.workerProfileId) === workerId);
    // A task dropped from a list reloaded since is no longer chosen.
    const offered = lists.data.some((list) => list.tasks.some((task) => String(task.taskId) === taskId));
    return (
      <>
        <TestForm
          userId={userId}
          workers={workers.data}
          catalogue={catalogue}
          lists={lists.data}
          workerId={workerId}
          taskId={offered ? taskId : ""}
          onWorker={setWorkerId}
          onTask={setTaskId}
          onRecorded={() => setRecorded((n) => n + 1)}
          onListChanged={lists.reload}
        />
        {/* Keyed: one worker's list never shows under another's name. */}
        {worker && (
          <PastTests
            key={worker.workerProfileId}
            userId={userId}
            worker={worker}
            catalogue={catalogue}
            recorded={recorded}
          />
        )}
      </>
    );
  }

  return (
    <Screen word="assessor">
      <Title>{tHome("assessor")}</Title>
      <p className="mt-2 max-w-prose text-muted">{t("intro")}</p>
      {content()}
    </Screen>
  );
}

/** Something this page needs could not be loaded: say which, and offer to ask again. */
function Failed({ text, retry }: { text: string; retry: () => void }) {
  const t = useTranslations("assessor");
  return (
    <div className="mt-5 grid justify-items-start gap-4">
      <Notice tone="offline" role="alert">
        {text}
      </Notice>
      <Button variant="secondary" onClick={retry}>
        <RetryIcon className="size-5 shrink-0" />
        {t("retry")}
      </Button>
    </div>
  );
}

function Problems({ problems }: { problems: AssessorProblem[] }) {
  const t = useTranslations("assessor.problems");
  return problems.map((problem) => (
    <Notice key={problem} tone="danger" role="alert">
      {t(problem)}
    </Notice>
  ));
}

const only = (problems: AssessorProblem[], ...mine: AssessorProblem[]) => problems.filter((p) => mine.includes(p));
const SCORE: AssessorProblem[] = ["scoreMissing", "scoreWhole", "scoreRange"];
const WHEN: AssessorProblem[] = ["when", "future"];
const FIELD_PROBLEMS: AssessorProblem[] = ["worker", "task", ...SCORE, ...WHEN, "notesLong"];

type TestFormProps = {
  userId: number;
  workers: PilotWorker[];
  catalogue: TaskCatalogue;
  /** Each trade's current practical-test list: only their tasks are offered. */
  lists: PracticalTestListDto[];
  workerId: string;
  taskId: string;
  onWorker: (id: string) => void;
  onTask: (id: string) => void;
  onRecorded: () => void;
  /** The server said the list changed since it was loaded. */
  onListChanged: () => void;
};

function TestForm(props: TestFormProps) {
  const { userId, workers, catalogue, lists, workerId, taskId, onWorker, onTask, onRecorded, onListChanged } = props;
  const t = useTranslations("assessor");
  const name = useName();
  const workerLabel = useWorkerLabel();
  const { api } = useServices();
  const ids = { worker: useId(), task: useId(), score: useId(), when: useId(), notes: useId(), count: useId() };
  const [score, setScore] = useState("");
  // Now, to the minute: cut down, so the default is never ahead of the clock.
  const [conductedAt, setConductedAt] = useState(() => localMinute(new Date()));
  // Until the assessor sets the time, it follows the clock: a page left open
  // for an hour must not date the next test an hour early.
  const [timeSet, setTimeSet] = useState(false);
  const [notes, setNotes] = useState("");
  const [problems, setProblems] = useState<AssessorProblem[]>([]);
  const [saved, setSaved] = useState<PilotWorker | null>(null);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  function changed() {
    setSaved(null);
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy.current) return;
    setSaved(null);
    const now = new Date();
    const when = timeSet ? conductedAt : localMinute(now);
    setConductedAt(when);
    const list = lists.find((each) => each.tasks.some((task) => String(task.taskId) === taskId));
    const listId = list ? String(list.id) : "";
    const checked = checkPracticalTest(
      { workerProfileId: workerId, taskId, listId, score, conductedAt: when, notes },
      now,
    );
    if ("problems" in checked) return setProblems(checked.problems);
    const worker = workers.find((each) => each.workerProfileId === checked.request.workerProfileId) ?? null;
    busy.current = true;
    setSending(true);
    setProblems([]);
    try {
      await api.request<PracticalTestDto>("POST", "/api/v1/pilot/practical-tests", checked.request, {
        asUser: userId,
        timeoutMs: 30_000,
      });
      // Ready for the same worker's next task, or the next worker on this one.
      setScore("");
      setNotes("");
      setConductedAt(localMinute(new Date()));
      setTimeSet(false);
      setSaved(worker);
      onRecorded();
    } catch (e) {
      console.warn("Could not record the practical test", e);
      const found = practicalProblemsFrom(e);
      setProblems(found);
      // It may have landed: the list shows whether it did.
      if (found.includes("unsure")) onRecorded();
      // The tasks offered are out of date: fetched again, and the task chosen again.
      if (found.includes("listChanged")) onListChanged();
    } finally {
      busy.current = false;
      setSending(false);
    }
  }

  const invalid = (...mine: AssessorProblem[]) => only(problems, ...mine).length > 0;
  // By trade, named as the catalogue names it; the tasks are the current list's.
  const groups = lists
    .map((list) => ({
      list,
      trade: catalogue.trades.find((trade) => trade.id === list.tradeId) ?? null,
      tasks: list.tasks.map((task) => ({ id: task.taskId, nameEn: task.nameEn, nameHi: task.nameHi })),
    }))
    .filter((group) => group.tasks.length > 0);

  return (
    <form method="post" noValidate onSubmit={submit} className="mt-6">
      {saved && (
        <Notice tone="ok" role="status" className="mb-5">
          {t("saved", { name: workerLabel(saved) })}
        </Notice>
      )}
      {/* Nothing can change while a save is out: its answer is about what was sent. */}
      <fieldset className={`${PLAIN_FIELDSET} grid gap-5`} disabled={sending}>
        <div className={FIELD}>
          <label htmlFor={ids.worker} className={LABEL}>
            {t("worker")}
          </label>
          <select
            id={ids.worker}
            value={workerId}
            aria-invalid={invalid("worker")}
            className={INPUT}
            onChange={(e) => {
              onWorker(e.target.value);
              changed();
            }}
          >
            <option value="">{t("chooseWorker")}</option>
            {workers.map((worker) => (
              <option key={worker.workerProfileId} value={worker.workerProfileId}>
                {workerLabel(worker)}
              </option>
            ))}
          </select>
          <Problems problems={only(problems, "worker")} />
        </div>

        <div className={FIELD}>
          <label htmlFor={ids.task} className={LABEL}>
            {t("task")}
          </label>
          <select
            id={ids.task}
            value={taskId}
            aria-invalid={invalid("task")}
            className={INPUT}
            onChange={(e) => {
              onTask(e.target.value);
              changed();
            }}
          >
            <option value="">{t("chooseTask")}</option>
            {groups.map(({ list, trade, tasks }) => (
              <optgroup key={list.id} label={trade ? name(trade) : list.tradeCode}>
                {tasks.map((task) => (
                  <option key={task.id} value={task.id}>
                    {name(task)}
                  </option>
                ))}
              </optgroup>
            ))}
          </select>
          <Problems problems={only(problems, "task")} />
        </div>

        <div className={FIELD}>
          <label htmlFor={ids.score} className={LABEL}>
            {t("score")}
          </label>
          {/* Text, not type=number: that would let 1e2, 7.5 and -1 through as numbers. */}
          <input
            id={ids.score}
            type="text"
            inputMode="numeric"
            autoComplete="off"
            value={score}
            aria-invalid={invalid(...SCORE)}
            className={`${INPUT} max-w-40`}
            onChange={(e) => {
              setScore(e.target.value);
              changed();
            }}
          />
          <Problems problems={only(problems, ...SCORE)} />
        </div>

        <div className={FIELD}>
          <label htmlFor={ids.when} className={LABEL}>
            {t("conductedAt")}
          </label>
          <input
            id={ids.when}
            type="datetime-local"
            value={conductedAt}
            aria-invalid={invalid(...WHEN)}
            className={`${INPUT} max-w-xs`}
            onChange={(e) => {
              setConductedAt(e.target.value);
              setTimeSet(true);
              changed();
            }}
          />
          <Problems problems={only(problems, ...WHEN)} />
        </div>

        <div className={FIELD}>
          <label htmlFor={ids.notes} className={LABEL}>
            {t("notes")}
          </label>
          <textarea
            id={ids.notes}
            rows={4}
            maxLength={NOTES_MAX}
            value={notes}
            aria-describedby={ids.count}
            aria-invalid={invalid("notesLong")}
            className={`${INPUT} resize-y`}
            onChange={(e) => {
              setNotes(e.target.value);
              changed();
            }}
          />
          <p id={ids.count} className="text-end text-sm text-muted">
            {t("notesCount", { count: String(notes.length) })}
          </p>
          <Problems problems={only(problems, "notesLong")} />
        </div>

        <Problems problems={problems.filter((p) => !FIELD_PROBLEMS.includes(p))} />
        <Button variant="primary" type="submit" className="min-h-14 w-full text-lg">
          <SaveIcon className="size-5 shrink-0" />
          {t(sending ? "saving" : "submit")}
        </Button>
      </fieldset>
    </form>
  );
}

type PastTestsProps = { userId: number; worker: PilotWorker; catalogue: TaskCatalogue; recorded: number };

/** The worker's practical tests by this assessor, newest first: their own marks, never the competency score. */
function PastTests({ userId, worker, catalogue, recorded }: PastTestsProps) {
  const t = useTranslations("assessor");
  const name = useName();
  const workerLabel = useWorkerLabel();
  const dateTime = useDateTime();
  const heading = useId();
  const tests = useOnline<PracticalTestDto[]>(
    userId,
    `/api/v1/pilot/practical-tests?workerProfileId=${worker.workerProfileId}`,
  );
  const { reload } = tests;
  const seen = useRef(recorded);

  useEffect(() => {
    if (seen.current === recorded) return;
    seen.current = recorded;
    reload();
  }, [recorded, reload]);

  function list() {
    if (tests.data === null) {
      return <Failed text={t("pastFailed")} retry={reload} />;
    }
    if (tests.data === undefined) return <Loading inline />;
    // Only this assessor's own. The server sends no other, but if it ever did,
    // another assessor's marks would anchor this one's.
    const own = tests.data.filter((test) => test.assessorUserId === userId);
    if (own.length === 0) return <p className="mt-3 text-muted">{t("noPast")}</p>;
    return (
      <ul className={`mt-3 ${ROWS}`}>
        {newestFirst(own).map((test) => {
          const task = catalogue.tasks.find((each) => each.id === test.taskId);
          return (
            <li key={test.id} className={`${ROW} grid gap-1`}>
              <div className="flex flex-wrap items-baseline justify-between gap-x-4">
                <strong className="font-semibold">{task ? name(task) : t("unknownTask")}</strong>
                <span className="font-display text-lg font-bold tabular-nums">
                  {t("pastMarks", { score: String(test.score) })}
                </span>
              </div>
              <p className="text-sm text-muted">{t("pastWhen", { time: dateTime(test.conductedAt) })}</p>
              {test.notes && <p className="whitespace-pre-wrap text-muted">{t("pastNotes", { notes: test.notes })}</p>}
            </li>
          );
        })}
      </ul>
    );
  }

  return (
    <section aria-labelledby={heading} className="mt-12 border-t border-line pt-8">
      <h2 id={heading} className="text-lg font-bold">
        {t("past", { name: workerLabel(worker) })}
      </h2>
      {list()}
    </section>
  );
}
