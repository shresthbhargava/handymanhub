"use client";

import { useTranslations } from "next-intl";
import { useId, useRef, useState, type FormEvent } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { TradeSelect } from "@/components/admin/SupervisorPicker";
import { useOnline } from "@/components/admin/useOnline";
import { useLocale } from "@/i18n/I18nProvider";
import type { PracticalTestListDto, TaskResponse, TradeResponse } from "@/lib/api/types";
import {
  currentOf,
  draftOf,
  freezeNeedsConfirm,
  freezeRequest,
  listProblemsFrom,
  nextVersion,
  REASON_MAX,
  tasksChanged,
  type ListProblem,
} from "@/lib/practicalTestLists";
import { useServices } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";
import { FIELD, LABEL, PLAIN_FIELDSET } from "@/components/admin/fields";
import { Loading } from "@/components/Loading";
import { Button } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { Choice, INPUT } from "@/components/ui/Field";
import { ChevronDownIcon, LockIcon, PlusIcon, SaveIcon } from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { ROWS } from "@/components/ui/Screen";

// The tasks every worker in a trade is tested on (analysis/README.md,
// amendment 19). Online only, like every admin screen.

export default function TestListsPage() {
  return <AdminScreen title="testLists">{(userId) => <TestLists userId={userId} />}</AdminScreen>;
}

type Named = { nameEn: string; nameHi: string };

function useName() {
  const { locale } = useLocale();
  return (thing: Named) => (locale === "hi" ? thing.nameHi : thing.nameEn);
}

function TestLists({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [tradeId, setTradeId] = useState("");

  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (!trades.data) return <Loading inline />;
  const trade = trades.data.find((each) => String(each.id) === tradeId);
  return (
    <>
      <p className="mt-2 max-w-prose text-muted">{t("lists.help")}</p>
      {trades.data.length === 0 ? (
        <p className="mt-4 text-muted">{t("noTrades")}</p>
      ) : (
        <div className="mt-5 max-w-xl">
          <TradeSelect trades={trades.data} value={tradeId} onChange={setTradeId} />
        </div>
      )}
      {/* Keyed: nothing ticked for one trade is left for another. */}
      {trade && <TradeLists key={trade.id} userId={userId} trade={trade} />}
    </>
  );
}

function Problems({ problems }: { problems: ListProblem[] }) {
  const t = useTranslations("admin.lists.problems");
  return problems.map((problem) => (
    <Notice key={problem} tone="danger" role="alert">
      {t(problem)}
    </Notice>
  ));
}

/** One request at a time on the screen; a tap while one is out is ignored. */
function useSend(userId: number) {
  const { api } = useServices();
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  async function send(
    method: string,
    path: string,
    body: unknown,
  ): Promise<PracticalTestListDto | ListProblem[] | null> {
    if (busy.current) return null;
    busy.current = true;
    setSending(true);
    try {
      return await api.request<PracticalTestListDto>(method, path, body, { asUser: userId, timeoutMs: 30_000 });
    } catch (e) {
      console.warn(`Could not ${method} ${path}`, e);
      return listProblemsFrom(e);
    } finally {
      busy.current = false;
      setSending(false);
    }
  }

  return { sending, send };
}

function TradeLists({ userId, trade }: { userId: number; trade: TradeResponse }) {
  const t = useTranslations("admin");
  const lists = useOnline<PracticalTestListDto[]>(userId, `/api/v1/pilot/practical-test-lists?tradeId=${trade.id}`);
  const tasks = useOnline<TaskResponse[]>(userId, `/api/v1/trades/${encodeURIComponent(trade.code)}/tasks`);
  const { sending, send } = useSend(userId);
  const [problems, setProblems] = useState<ListProblem[]>([]);
  const [frozen, setFrozen] = useState<PracticalTestListDto | null>(null);

  if (lists.data === null) return <LoadFailed retry={lists.reload} />;
  if (tasks.data === null) return <LoadFailed retry={tasks.reload} />;
  if (!lists.data || !tasks.data) return <Loading inline />;
  const all = lists.data;
  const current = currentOf(all);
  const draft = draftOf(all);
  const older = all.filter((list) => list.frozenAt !== null && !list.current);

  /** Applied to the latest lists, not the ones this render saw. */
  function replace(list: PracticalTestListDto) {
    lists.setData((now) => {
      const others = now.filter((each) => each.id !== list.id);
      // Freezing one makes it current, and the one before it no longer.
      const updated = list.current ? others.map((each) => ({ ...each, current: false })) : others;
      return [list, ...updated].sort((a, b) => b.version - a.version);
    });
  }

  async function start() {
    setFrozen(null);
    const answer = await send("POST", "/api/v1/admin/practical-test-lists", {
      tradeId: trade.id,
      taskIds: current ? current.tasks.map((task) => task.taskId) : [],
    });
    if (answer === null) return;
    if (Array.isArray(answer)) return setProblems(answer);
    setProblems([]);
    replace(answer);
  }

  return (
    <section className="mt-8 grid gap-8 border-t border-line pt-8">
      {current ? (
        <ListView list={current} heading={t("lists.current", { version: current.version })} />
      ) : (
        <p className="text-muted">{t("lists.noCurrent")}</p>
      )}
      {frozen && (
        <Notice tone="ok" role="status">
          {t("lists.frozen", { version: frozen.version })}
        </Notice>
      )}
      {draft ? (
        <DraftEditor
          // A new editor for each draft, with its saved tasks ticked.
          key={draft.id}
          userId={userId}
          draft={draft}
          tasks={tasks.data}
          lists={all}
          onSaved={replace}
          onFrozen={(list) => {
            replace(list);
            setFrozen(list);
          }}
          onStale={lists.reload}
        />
      ) : (
        <div className="grid max-w-xl justify-items-start gap-3">
          {current && <p className="text-muted">{t("lists.startHelp")}</p>}
          <Problems problems={problems} />
          <Button variant="primary" disabled={sending} onClick={start}>
            <PlusIcon className="size-5 shrink-0" />
            {t(sending ? "saving" : "lists.start", { version: nextVersion(all) })}
          </Button>
        </div>
      )}
      {older.length > 0 && (
        <details className="group rounded-lg border border-line">
          <summary
            className={
              "flex min-h-14 cursor-pointer list-none items-center gap-3 px-4 py-3 font-display text-lg font-bold " +
              "[&::-webkit-details-marker]:hidden"
            }
          >
            <ChevronDownIcon className="size-5 shrink-0 -rotate-90 group-open:rotate-0" />
            {t("lists.older")}
          </summary>
          <div className="grid gap-8 border-t border-line p-4">
            {older.map((list) => (
              <ListView key={list.id} list={list} heading={t("lists.version", { version: list.version })} />
            ))}
          </div>
        </details>
      )}
    </section>
  );
}

/** A frozen list: what the deviations log needs, and its tasks. */
function ListView({ list, heading }: { list: PracticalTestListDto; heading: string }) {
  const t = useTranslations("admin");
  const name = useName();
  const dateTime = useDateTime();
  const id = useId();
  return (
    // A frozen list is a record: a card.
    <Card as="section" aria-labelledby={id} className="grid gap-3">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <h3 id={id} className="text-lg">
          {heading}
        </h3>
        {list.frozenAt && (
          <Badge tone="neutral">
            <LockIcon className="size-4 shrink-0" />
            {t("lists.frozenAt", { time: dateTime(list.frozenAt) })}
          </Badge>
        )}
      </div>
      <div className="grid gap-1 text-sm text-muted">
        <p>{t("lists.listId", { id: String(list.id) })}</p>
        <p>{t("lists.testCount", { count: String(list.testCount) })}</p>
        <p className="wrap-anywhere">{t("lists.sha", { sha: list.taskCodesSha256 })}</p>
      </div>
      <MissingSafety list={list} />
      <ul className={ROWS}>
        {list.tasks.map((task) => (
          <li key={task.taskId} className="flex flex-wrap items-baseline justify-between gap-x-4 py-2.5">
            <strong className="font-semibold">{name(task)}</strong>
            <span className="text-sm text-muted wrap-anywhere">{t("codeValue", { code: task.code })}</span>
          </li>
        ))}
      </ul>
    </Card>
  );
}

function MissingSafety({ list }: { list: PracticalTestListDto }) {
  const t = useTranslations("admin");
  if (list.missingSafetyCritical.length === 0) return null;
  return (
    <Notice tone="danger" role="alert">
      {t("lists.missingSafety", { codes: list.missingSafetyCritical.join(", ") })}
    </Notice>
  );
}

type DraftEditorProps = {
  userId: number;
  draft: PracticalTestListDto;
  tasks: TaskResponse[];
  lists: PracticalTestListDto[];
  onSaved: (list: PracticalTestListDto) => void;
  onFrozen: (list: PracticalTestListDto) => void;
  /** The server's lists differ from the ones shown. */
  onStale: () => void;
};

function DraftEditor({ userId, draft, tasks, lists, onSaved, onFrozen, onStale }: DraftEditorProps) {
  const t = useTranslations("admin");
  const name = useName();
  const id = useId();
  const reasonId = useId();
  const { sending, send } = useSend(userId);
  const [chosen, setChosen] = useState<Set<number>>(() => new Set(draft.tasks.map((task) => task.taskId)));
  const [confirmed, setConfirmed] = useState(false);
  const [reason, setReason] = useState("");
  const [problems, setProblems] = useState<ListProblem[]>([]);
  const [saved, setSaved] = useState(false);
  const needsConfirm = freezeNeedsConfirm(lists);
  const current = currentOf(lists);
  const dirty = tasksChanged(draft, chosen);

  function toggle(taskId: number, on: boolean) {
    setSaved(false);
    setChosen((now) => {
      const next = new Set(now);
      if (on) next.add(taskId);
      else next.delete(taskId);
      return next;
    });
  }

  function failed(found: ListProblem[]) {
    setProblems(found);
    if (found.some((problem) => ["draftExists", "frozen", "needsConfirm", "conflict", "notFound"].includes(problem)))
      onStale();
  }

  async function save() {
    setSaved(false);
    const answer = await send("PUT", `/api/v1/admin/practical-test-lists/${draft.id}/tasks`, { taskIds: [...chosen] });
    if (answer === null) return;
    if (Array.isArray(answer)) return failed(answer);
    setProblems([]);
    setSaved(true);
    onSaved(answer);
  }

  async function freeze(event: FormEvent) {
    event.preventDefault();
    setSaved(false);
    if (dirty) return setProblems([]);
    const request = freezeRequest(needsConfirm, confirmed, reason);
    if ("problems" in request) return setProblems(request.problems);
    const answer = await send("POST", `/api/v1/admin/practical-test-lists/${draft.id}/freeze`, request.body);
    if (answer === null) return;
    if (Array.isArray(answer)) return failed(answer);
    setProblems([]);
    onFrozen(answer);
  }

  return (
    <section aria-labelledby={id} className="rounded-lg border-2 border-dashed border-field p-4 sm:p-5">
      <h3 id={id} className="text-lg">
        {t("lists.draft", { version: draft.version })}
      </h3>
      {saved && (
        <Notice tone="ok" role="status" className="mt-3">
          {t("lists.saved")}
        </Notice>
      )}
      <form method="post" noValidate onSubmit={freeze} className="mt-4">
        <fieldset className={`${PLAIN_FIELDSET} grid max-w-xl gap-4`} disabled={sending}>
          <fieldset className={PLAIN_FIELDSET}>
            <legend className="mb-1 p-0 font-semibold">{t("lists.chooseTasks")}</legend>
            {tasks.length === 0 && <p className="text-muted">{t("lists.noTasks")}</p>}
            {tasks.map((task) => (
              <Choice
                key={task.id}
                type="checkbox"
                checked={chosen.has(task.id)}
                onChange={(e) => toggle(task.id, e.target.checked)}
              >
                {name(task)} <span className="text-muted">({task.code})</span>
                {task.safetyCritical && (
                  <Badge tone="danger" className="ms-2">
                    {t("safetyCritical")}
                  </Badge>
                )}
              </Choice>
            ))}
          </fieldset>
          {/* The server's view, of the saved tasks. */}
          {!dirty && <MissingSafety list={draft} />}
          <Button variant="secondary" disabled={!dirty} onClick={save} className="justify-self-start">
            <SaveIcon className="size-5 shrink-0" />
            {t(sending ? "saving" : "lists.saveTasks")}
          </Button>
          {dirty && <Notice tone="waiting">{t("lists.unsaved")}</Notice>}

          {needsConfirm && current && (
            <div className="grid gap-3 rounded-md border-2 border-danger p-4">
              <Notice tone="danger" role="alert">
                {t("lists.cohortWarning", { count: String(current.testCount), version: current.version })}
              </Notice>
              <Choice type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)}>
                {t("lists.confirm")}
              </Choice>
              <div className={FIELD}>
                <label htmlFor={reasonId} className={LABEL}>
                  {t("lists.reason")}
                </label>
                <textarea
                  className={`${INPUT} resize-y`}
                  id={reasonId}
                  rows={3}
                  maxLength={REASON_MAX}
                  value={reason}
                  aria-invalid={problems.includes("reason")}
                  onChange={(e) => setReason(e.target.value)}
                />
              </div>
            </div>
          )}
          {/* Also with no test entered yet: one may have been held and not typed in. */}
          {current && (
            <Notice tone="info">
              <strong className="font-semibold">
                {t("lists.enterFirst", { version: current.version, next: draft.version })}
              </strong>
            </Notice>
          )}
          <Problems problems={problems} />
          <Button variant="primary" type="submit" disabled={dirty} className="justify-self-start">
            <LockIcon className="size-5 shrink-0" />
            {t("lists.freeze", { version: draft.version })}
          </Button>
        </fieldset>
      </form>
    </section>
  );
}
