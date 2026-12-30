"use client";

import { useTranslations } from "next-intl";
import { createContext, useContext, useMemo, useRef, useState, type FormEvent, type ReactNode } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { Alerts, Input, only, Select } from "@/components/admin/fields";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { TradeSelect } from "@/components/admin/SupervisorPicker";
import { useOnline } from "@/components/admin/useOnline";
import { useLocale } from "@/i18n/I18nProvider";
import type { SkillResponse, TaskResponse, TradeResponse } from "@/lib/api/types";
import {
  addRow,
  catalogueProblemsFrom,
  moveRow,
  readRubric,
  removeRow,
  rubricChanged,
  rubricJsonOf,
  rubricProblems,
  startRubric,
  taskProblems,
  taskRequest,
  tradeProblems,
  updateRow,
  type RubricDraft,
  type TaskFields,
  type TradeFields,
} from "@/lib/catalogue";
import type { Problem } from "@/lib/onboarding";
import { useServices } from "@/lib/services";

export default function CataloguePage() {
  return <AdminScreen title="catalogue">{(userId) => <Catalogue userId={userId} />}</AdminScreen>;
}

type Named = { nameEn: string; nameHi: string };
type Done = { key: "saved" | "added"; what: Named };

function useName() {
  const { locale } = useLocale();
  return (thing: Named) => (locale === "hi" ? thing.nameHi : thing.nameEn);
}

/**
 * One save at a time on the whole page. While one is out, every other save
 * control is disabled, and a tap that gets past them is refused here: two
 * answers arriving in either order could otherwise leave old values showing.
 */
type Saving = { sending: boolean; claim: () => boolean; release: () => void };
const SavingContext = createContext<Saving | null>(null);

function SavingProvider({ children }: { children: ReactNode }) {
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const claimed = useRef(false);
  const saving = useMemo<Saving>(
    () => ({
      sending,
      claim: () => {
        if (claimed.current) return false;
        claimed.current = true;
        setSending(true);
        return true;
      },
      release: () => {
        claimed.current = false;
        setSending(false);
      },
    }),
    [sending],
  );
  return <SavingContext.Provider value={saving}>{children}</SavingContext.Provider>;
}

function useSaving(): Saving {
  const saving = useContext(SavingContext);
  if (!saving) throw new Error("useSaving needs a SavingProvider");
  return saving;
}

function Catalogue({ userId }: { userId: number }) {
  return (
    <SavingProvider>
      <Trades userId={userId} />
    </SavingProvider>
  );
}

function Trades({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [tradeId, setTradeId] = useState("");
  // Changing trade while a task is being saved would lose its answer.
  const { sending } = useSaving();

  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (!trades.data) return <p role="status">{tCommon("loading")}</p>;
  const list = trades.data;
  const trade = list.find((each) => String(each.id) === tradeId);

  return (
    <>
      <h2>{t("trades")}</h2>
      {list.length === 0 ? (
        <p>{t("noTrades")}</p>
      ) : (
        <fieldset className="plain" disabled={sending}>
          <TradeSelect trades={list} value={tradeId} onChange={setTradeId} />
        </fieldset>
      )}
      {/* Keyed: nothing typed for one trade's tasks is left for another's. */}
      {trade && <Tasks key={trade.id} userId={userId} trade={trade} />}
      <SkillTrades userId={userId} trades={list} />
      <TradeForm
        userId={userId}
        onCreated={(created) => {
          // Applied to the latest list, not the one this render saw.
          trades.setData((now) => [...now, created]);
          setTradeId(String(created.id));
        }}
      />
    </>
  );
}

/** Which trade each marketplace skill's jobs belong to: saved as soon as it is chosen. */
function SkillTrades({ userId, trades }: { userId: number; trades: TradeResponse[] }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const name = useName();
  const skills = useOnline<SkillResponse[]>(userId, "/api/v1/skills");
  const { locked, send } = useSend(userId);
  const [problems, setProblems] = useState<Problem[]>([]);
  const [saved, setSaved] = useState<string | null>(null);

  async function link(skill: SkillResponse, tradeId: string) {
    setProblems([]);
    setSaved(null);
    const body = { tradeId: tradeId === "" ? null : Number(tradeId) };
    const answer = await send<SkillResponse>("PATCH", `/api/v1/skills/${skill.id}`, body);
    if (answer === null) return;
    if (Array.isArray(answer)) return setProblems(answer);
    skills.setData((now) => now.map((each) => (each.id === answer.id ? answer : each)));
    setSaved(answer.name);
  }

  return (
    <section aria-labelledby="skill-trades">
      <h2 id="skill-trades">{t("skills")}</h2>
      <p>{t("skillsHelp")}</p>
      {skills.data === null && <LoadFailed retry={skills.reload} />}
      {skills.data === undefined && <p role="status">{tCommon("loading")}</p>}
      {skills.data?.length === 0 && <p>{t("noSkills")}</p>}
      <fieldset className="plain" disabled={locked}>
        {skills.data?.map((skill) => (
          <Select
            key={skill.id}
            label={skill.name}
            value={skill.tradeId === null ? "" : String(skill.tradeId)}
            onChange={(tradeId) => void link(skill, tradeId)}
          >
            <option value="">{t("noTradeLinked")}</option>
            {trades.map((trade) => (
              <option key={trade.id} value={trade.id}>
                {name(trade)}
              </option>
            ))}
          </Select>
        ))}
      </fieldset>
      <Alerts problems={problems} />
      {saved && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("saved", { name: saved })}
        </p>
      )}
    </section>
  );
}

function Tasks({ userId, trade }: { userId: number; trade: TradeResponse }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const name = useName();
  const tasks = useOnline<TaskResponse[]>(userId, `/api/v1/trades/${encodeURIComponent(trade.code)}/tasks`);
  const [editing, setEditing] = useState<number | null>(null);
  // Kept untranslated, so that it follows a change of language.
  const [done, setDone] = useState<Done | null>(null);
  const [created, setCreated] = useState(0);
  const { sending } = useSaving();

  if (tasks.data === null) return <LoadFailed retry={tasks.reload} />;
  if (!tasks.data) return <p role="status">{tCommon("loading")}</p>;
  const list = tasks.data;

  return (
    <section>
      <h2>{t("tasksIn", { name: name(trade) })}</h2>
      {done && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t(done.key, { name: name(done.what) })}
        </p>
      )}
      {list.length === 0 && <p>{t("noTasks")}</p>}
      <ul className="rows">
        {list.map((task) => (
          <li key={task.id}>
            <strong>{name(task)}</strong>
            <p className="id">{t("codeValue", { code: task.code })}</p>
            <p>{t("difficultyValue", { value: String(task.difficulty) })}</p>
            {task.safetyCritical && (
              <p>
                <span className="badge overdue">
                  <span aria-hidden="true">⚠️</span> {t("safetyCritical")}
                </span>
              </p>
            )}
            {task.nosCode && <p className="id">{t("nosCodeValue", { code: task.nosCode })}</p>}
            {editing === task.id ? (
              <TaskForm
                userId={userId}
                tradeCode={trade.code}
                task={task}
                onSaved={(saved) => {
                  tasks.setData((now) => now.map((each) => (each.id === saved.id ? saved : each)));
                  setEditing(null);
                  setDone({ key: "saved", what: saved });
                }}
                onCancel={() => setEditing(null)}
              />
            ) : (
              <button
                type="button"
                disabled={sending}
                onClick={() => {
                  setEditing(task.id);
                  setDone(null);
                }}
              >
                <span aria-hidden="true">✏️</span> {t("editTask")}
              </button>
            )}
          </li>
        ))}
      </ul>
      <h3>{t("newTask", { name: name(trade) })}</h3>
      <TaskForm
        // A new form, empty, after each task added.
        key={created}
        userId={userId}
        tradeCode={trade.code}
        onSaved={(saved) => {
          tasks.setData((now) => [...now, saved]);
          setCreated((n) => n + 1);
          setDone({ key: "added", what: saved });
        }}
      />
    </section>
  );
}

/**
 * A save, if no other is out on the page: null when refused. sending is this
 * form's own; locked is true while any save on the page is out.
 */
function useSend(userId: number) {
  const { api } = useServices();
  const saving = useSaving();
  const [sending, setSending] = useState(false);

  async function send<T>(method: string, path: string, body: unknown): Promise<T | Problem[] | null> {
    if (!saving.claim()) return null;
    setSending(true);
    try {
      return await api.request<T>(method, path, body, { asUser: userId, timeoutMs: 30_000 });
    } catch (e) {
      console.warn(`Could not ${method} ${path}`, e);
      return catalogueProblemsFrom(e);
    } finally {
      setSending(false);
      saving.release();
    }
  }

  return { sending, locked: saving.sending, send };
}

const EMPTY_TASK: TaskFields = { code: "", nameEn: "", nameHi: "", difficulty: "", safetyCritical: false, nosCode: "" };

type TaskFormProps = {
  userId: number;
  tradeCode: string;
  /** The task to edit; none to add one. */
  task?: TaskResponse;
  onSaved: (task: TaskResponse) => void;
  onCancel?: () => void;
};

function TaskForm({ userId, tradeCode, task, onSaved, onCancel }: TaskFormProps) {
  const t = useTranslations("admin");
  const creating = !task;
  const { sending, locked, send } = useSend(userId);
  const [fields, setFields] = useState<TaskFields>(() =>
    task
      ? {
          code: task.code,
          nameEn: task.nameEn,
          nameHi: task.nameHi,
          difficulty: String(task.difficulty),
          safetyCritical: task.safetyCritical,
          nosCode: task.nosCode ?? "",
        }
      : EMPTY_TASK,
  );
  const [initialRubric] = useState(() => readRubric(task?.rubricJson ?? null));
  const [rubric, setRubric] = useState<RubricDraft>(() => startRubric(task?.rubricJson ?? null));
  const [problems, setProblems] = useState<Problem[]>([]);
  // Compared, not flagged on the first keystroke: a change undone is no change, and the stored rubric is kept.
  const rubricDirty = creating || rubricChanged(initialRubric, rubric.rows);
  const set = (change: Partial<TaskFields>) => setFields((now) => ({ ...now, ...change }));

  async function submit(event: FormEvent) {
    event.preventDefault();
    const found = [...taskProblems(fields, creating), ...(rubricDirty ? rubricProblems(rubric.rows) : [])];
    setProblems(found);
    if (found.length > 0) return;
    const body = taskRequest(fields, creating, rubricDirty ? rubricJsonOf(rubric.rows) : undefined);
    const answer = task
      ? await send<TaskResponse>("PUT", `/api/v1/admin/tasks/${task.id}`, body)
      : await send<TaskResponse>("POST", `/api/v1/admin/trades/${encodeURIComponent(tradeCode)}/tasks`, body);
    if (answer === null) return;
    if (Array.isArray(answer)) setProblems(answer);
    else onSaved(answer);
  }

  const RUBRIC: Problem[] = ["rubricEmpty", "rubricText", "rubricDuplicate", "rubricInvalid"];
  const FIELDS: Problem[] = ["code", "codeTaken", "nameEn", "nameHi", "difficulty", "nosCode", ...RUBRIC];

  return (
    <form method="post" noValidate onSubmit={submit} className="task-form">
      {/* Nothing can change while a save is out: the form closes on its answer. */}
      <fieldset className="plain" disabled={locked}>
        {creating && (
          <Input
            label={t("taskCode")}
            value={fields.code}
            maxLength={60}
            autoCapitalize="characters"
            onChange={(e) => set({ code: e.target.value.toUpperCase() })}
            problems={only(problems, "code", "codeTaken")}
          />
        )}
        <Input
          label={t("nameEn")}
          lang="en"
          value={fields.nameEn}
          maxLength={150}
          onChange={(e) => set({ nameEn: e.target.value })}
          problems={only(problems, "nameEn")}
        />
        <Input
          label={t("nameHi")}
          lang="hi"
          value={fields.nameHi}
          maxLength={150}
          onChange={(e) => set({ nameHi: e.target.value })}
          problems={only(problems, "nameHi")}
        />
        <Select
          label={t("difficulty")}
          value={fields.difficulty}
          onChange={(difficulty) => set({ difficulty })}
          problems={only(problems, "difficulty")}
        >
          <option value="">{t("problems.difficulty")}</option>
          {[1, 2, 3, 4, 5].map((n) => (
            <option key={n} value={n}>
              {n}
            </option>
          ))}
        </Select>
        <div className="checklist">
          <label>
            <input
              type="checkbox"
              checked={fields.safetyCritical}
              onChange={(e) => set({ safetyCritical: e.target.checked })}
            />
            {t("safetyCritical")}
          </label>
        </div>
        <Input
          label={t("nosCode")}
          value={fields.nosCode}
          maxLength={30}
          onChange={(e) => set({ nosCode: e.target.value })}
          problems={only(problems, "nosCode")}
        />
        <RubricEditor draft={rubric} onChange={setRubric} problems={only(problems, ...RUBRIC)} />
        <Alerts problems={problems.filter((p) => !FIELDS.includes(p))} />
        <button type="submit" className="primary">
          <span aria-hidden="true">💾</span> {t(sending ? "saving" : creating ? "createTask" : "save")}
        </button>
        {onCancel && (
          <button type="button" onClick={onCancel}>
            <span aria-hidden="true">✖️</span> {t("cancel")}
          </button>
        )}
      </fieldset>
    </form>
  );
}

function RubricEditor({
  draft,
  onChange,
  problems,
}: {
  draft: RubricDraft;
  onChange: (draft: RubricDraft) => void;
  problems: Problem[];
}) {
  const t = useTranslations("admin");
  const last = draft.rows.length - 1;
  return (
    <fieldset className="rubric">
      <legend>{t("rubric")}</legend>
      {draft.rows.length === 0 && <p>{t("rubricNone")}</p>}
      {draft.rows.map((row, index) => (
        // Ids are unique (the server checks), and stay with their row when it moves.
        <fieldset key={String(row.id)} className="rubric-item">
          <legend>{t("rubricItem", { id: String(row.id) })}</legend>
          <Input
            label={t("textEn")}
            lang="en"
            value={row.textEn}
            onChange={(e) => onChange(updateRow(draft, index, { textEn: e.target.value }))}
          />
          <Input
            label={t("textHi")}
            lang="hi"
            value={row.textHi}
            onChange={(e) => onChange(updateRow(draft, index, { textHi: e.target.value }))}
          />
          <div className="actions">
            <button type="button" disabled={index === 0} onClick={() => onChange(moveRow(draft, index, -1))}>
              <span aria-hidden="true">⬆️</span> {t("moveUp")}
            </button>
            <button type="button" disabled={index === last} onClick={() => onChange(moveRow(draft, index, 1))}>
              <span aria-hidden="true">⬇️</span> {t("moveDown")}
            </button>
            <button type="button" onClick={() => onChange(removeRow(draft, index))}>
              <span aria-hidden="true">🗑️</span> {t("removeItem")}
            </button>
          </div>
        </fieldset>
      ))}
      <Alerts problems={problems} />
      <button type="button" onClick={() => onChange(addRow(draft))}>
        <span aria-hidden="true">➕</span> {t("addItem")}
      </button>
    </fieldset>
  );
}

const EMPTY_TRADE: TradeFields = { code: "", nameEn: "", nameHi: "" };

function TradeForm({ userId, onCreated }: { userId: number; onCreated: (trade: TradeResponse) => void }) {
  const t = useTranslations("admin");
  const name = useName();
  const { sending, locked, send } = useSend(userId);
  const [fields, setFields] = useState(EMPTY_TRADE);
  const [problems, setProblems] = useState<Problem[]>([]);
  const [added, setAdded] = useState<Named | null>(null);
  const set = (change: Partial<TradeFields>) => setFields((now) => ({ ...now, ...change }));

  async function submit(event: FormEvent) {
    event.preventDefault();
    setAdded(null);
    const found = tradeProblems(fields);
    setProblems(found);
    if (found.length > 0) return;
    const body = { code: fields.code, nameEn: fields.nameEn.trim(), nameHi: fields.nameHi.trim() };
    const answer = await send<TradeResponse>("POST", "/api/v1/admin/trades", body);
    if (answer === null) return;
    if (Array.isArray(answer)) return setProblems(answer);
    setFields(EMPTY_TRADE);
    setAdded(answer);
    onCreated(answer);
  }

  const FIELDS: Problem[] = ["code", "codeTaken", "nameEn", "nameHi"];
  return (
    <section aria-labelledby="new-trade">
      <h2 id="new-trade">{t("newTrade")}</h2>
      {added && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("added", { name: name(added) })}
        </p>
      )}
      <form method="post" noValidate onSubmit={submit}>
        <fieldset className="plain" disabled={locked}>
          <Input
            label={t("tradeCode")}
            value={fields.code}
            maxLength={40}
            autoCapitalize="characters"
            onChange={(e) => set({ code: e.target.value.toUpperCase() })}
            problems={only(problems, "code", "codeTaken")}
          />
          <Input
            label={t("nameEn")}
            lang="en"
            value={fields.nameEn}
            maxLength={100}
            onChange={(e) => set({ nameEn: e.target.value })}
            problems={only(problems, "nameEn")}
          />
          <Input
            label={t("nameHi")}
            lang="hi"
            value={fields.nameHi}
            maxLength={100}
            onChange={(e) => set({ nameHi: e.target.value })}
            problems={only(problems, "nameHi")}
          />
          <Alerts problems={problems.filter((p) => !FIELDS.includes(p))} />
          <button type="submit" className="primary">
            <span aria-hidden="true">➕</span> {t(sending ? "saving" : "createTrade")}
          </button>
        </fieldset>
      </form>
    </section>
  );
}
