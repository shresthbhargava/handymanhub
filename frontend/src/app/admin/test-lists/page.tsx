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
  const tCommon = useTranslations("common");
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [tradeId, setTradeId] = useState("");

  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (!trades.data) return <p role="status">{tCommon("loading")}</p>;
  const trade = trades.data.find((each) => String(each.id) === tradeId);
  return (
    <>
      <p>{t("lists.help")}</p>
      {trades.data.length === 0 ? (
        <p>{t("noTrades")}</p>
      ) : (
        <TradeSelect trades={trades.data} value={tradeId} onChange={setTradeId} />
      )}
      {/* Keyed: nothing ticked for one trade is left for another. */}
      {trade && <TradeLists key={trade.id} userId={userId} trade={trade} />}
    </>
  );
}

function Problems({ problems }: { problems: ListProblem[] }) {
  const t = useTranslations("admin.lists.problems");
  return problems.map((problem) => (
    <p key={problem} role="alert">
      <span aria-hidden="true">⚠️</span> {t(problem)}
    </p>
  ));
}

/** One request at a time on the screen; a tap while one is out is ignored. */
function useSend(userId: number) {
  const { api } = useServices();
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  async function send(method: string, path: string, body: unknown): Promise<PracticalTestListDto | ListProblem[] | null> {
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
  const tCommon = useTranslations("common");
  const lists = useOnline<PracticalTestListDto[]>(userId, `/api/v1/pilot/practical-test-lists?tradeId=${trade.id}`);
  const tasks = useOnline<TaskResponse[]>(userId, `/api/v1/trades/${encodeURIComponent(trade.code)}/tasks`);
  const { sending, send } = useSend(userId);
  const [problems, setProblems] = useState<ListProblem[]>([]);
  const [frozen, setFrozen] = useState<PracticalTestListDto | null>(null);

  if (lists.data === null) return <LoadFailed retry={lists.reload} />;
  if (tasks.data === null) return <LoadFailed retry={tasks.reload} />;
  if (!lists.data || !tasks.data) return <p role="status">{tCommon("loading")}</p>;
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
    <section>
      {current ? <ListView list={current} heading={t("lists.current", { version: current.version })} /> : <p>{t("lists.noCurrent")}</p>}
      {frozen && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("lists.frozen", { version: frozen.version })}
        </p>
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
        <>
          {current && <p>{t("lists.startHelp")}</p>}
          <Problems problems={problems} />
          <button type="button" className="primary" disabled={sending} onClick={start}>
            <span aria-hidden="true">➕</span> {t(sending ? "saving" : "lists.start", { version: nextVersion(all) })}
          </button>
        </>
      )}
      {older.length > 0 && (
        <details>
          <summary>{t("lists.older")}</summary>
          {older.map((list) => (
            <ListView key={list.id} list={list} heading={t("lists.version", { version: list.version })} />
          ))}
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
    <section aria-labelledby={id}>
      <h3 id={id}>{heading}</h3>
      <p className="id">{t("lists.listId", { id: String(list.id) })}</p>
      {list.frozenAt && <p>{t("lists.frozenAt", { time: dateTime(list.frozenAt) })}</p>}
      <p>{t("lists.testCount", { count: String(list.testCount) })}</p>
      <p className="id">{t("lists.sha", { sha: list.taskCodesSha256 })}</p>
      <MissingSafety list={list} />
      <ul className="rows">
        {list.tasks.map((task) => (
          <li key={task.taskId}>
            <strong>{name(task)}</strong>
            <p className="id">{t("codeValue", { code: task.code })}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}

function MissingSafety({ list }: { list: PracticalTestListDto }) {
  const t = useTranslations("admin");
  if (list.missingSafetyCritical.length === 0) return null;
  return (
    <p role="alert">
      <span aria-hidden="true">⚠️</span> {t("lists.missingSafety", { codes: list.missingSafetyCritical.join(", ") })}
    </p>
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
    if (found.some((problem) => ["draftExists", "frozen", "needsConfirm", "conflict", "notFound"].includes(problem))) onStale();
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
    <section aria-labelledby={id}>
      <h3 id={id}>{t("lists.draft", { version: draft.version })}</h3>
      {saved && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("lists.saved")}
        </p>
      )}
      <form method="post" noValidate onSubmit={freeze}>
        <fieldset className="plain" disabled={sending}>
          <fieldset className="checklist">
            <legend>{t("lists.chooseTasks")}</legend>
            {tasks.length === 0 && <p>{t("lists.noTasks")}</p>}
            {tasks.map((task) => (
              <label key={task.id}>
                <input
                  type="checkbox"
                  checked={chosen.has(task.id)}
                  onChange={(e) => toggle(task.id, e.target.checked)}
                />
                {name(task)} ({task.code}){task.safetyCritical && ` · ⚠️ ${t("safetyCritical")}`}
              </label>
            ))}
          </fieldset>
          {/* The server's view, of the saved tasks. */}
          {!dirty && <MissingSafety list={draft} />}
          <button type="button" disabled={!dirty} onClick={save}>
            <span aria-hidden="true">💾</span> {t(sending ? "saving" : "lists.saveTasks")}
          </button>
          {dirty && <p>{t("lists.unsaved")}</p>}

          {needsConfirm && current && (
            <div className="danger">
              <p role="alert">
                <span aria-hidden="true">⚠️</span>{" "}
                {t("lists.cohortWarning", { count: String(current.testCount), version: current.version })}
              </p>
              <div className="checklist">
                <label>
                  <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
                  {t("lists.confirm")}
                </label>
              </div>
              <div className="field">
                <label htmlFor={reasonId}>{t("lists.reason")}</label>
                <textarea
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
            <p>
              <strong>{t("lists.enterFirst", { version: current.version, next: draft.version })}</strong>
            </p>
          )}
          <Problems problems={problems} />
          <button type="submit" className="primary" disabled={dirty}>
            <span aria-hidden="true">🔒</span> {t("lists.freeze", { version: draft.version })}
          </button>
        </fieldset>
      </form>
    </section>
  );
}
