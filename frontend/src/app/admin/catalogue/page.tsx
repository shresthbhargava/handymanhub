"use client";

import { useTranslations } from "next-intl";
import { useSearchParams } from "next/navigation";
import {
  createContext,
  Suspense,
  useContext,
  useMemo,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { Alerts, Input, only, PLAIN_FIELDSET, Select } from "@/components/admin/fields";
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
import { Loading } from "@/components/Loading";
import { Button } from "@/components/ui/Button";
import { Choice } from "@/components/ui/Field";
import {
  AlertIcon,
  ChevronDownIcon,
  ChevronUpIcon,
  CloseIcon,
  PencilIcon,
  PlusIcon,
  SaveIcon,
  TrashIcon,
} from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { ROW, ROWS } from "@/components/ui/Screen";

export default function CataloguePage() {
  return (
    <AdminScreen title="catalogue">
      {(userId) => (
        // A static export knows the query string only in the browser.
        <Suspense fallback={<Loading />}>
          <Catalogue userId={userId} />
        </Suspense>
      )}
    </AdminScreen>
  );
}

type Named = { nameEn: string; nameHi: string };

/** Each part of the page under a rule. */
const PART = "mt-10 border-t border-line pt-8";
const H2 = "text-lg font-bold sm:text-xl";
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
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  // ?trade=CODE opens that trade, as Add a person links to a trade it has just made.
  const linked = useSearchParams().get("trade");
  const [chosen, setTradeId] = useState<string | null>(null);
  const tradeId = chosen ?? String(trades.data?.find((each) => each.code === linked)?.id ?? "");
  // Changing trade while a task is being saved would lose its answer.
  const { sending } = useSaving();

  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (!trades.data) return <Loading inline />;
  const list = trades.data;
  const trade = list.find((each) => String(each.id) === tradeId);

  return (
    <>
      <h2 className={`mt-6 ${H2}`}>{t("trades")}</h2>
      {list.length === 0 ? (
        <p className="mt-3 text-muted">{t("noTrades")}</p>
      ) : (
        <fieldset className={`${PLAIN_FIELDSET} mt-3 max-w-xl`} disabled={sending}>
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
    <section aria-labelledby="skill-trades" className={PART}>
      <h2 id="skill-trades" className={H2}>
        {t("skills")}
      </h2>
      <p className="mt-2 max-w-prose text-muted">{t("skillsHelp")}</p>
      {skills.data === null && <LoadFailed retry={skills.reload} />}
      {skills.data === undefined && <Loading inline />}
      {skills.data?.length === 0 && <p className="mt-3 text-muted">{t("noSkills")}</p>}
      <fieldset className={`${PLAIN_FIELDSET} mt-4 grid max-w-xl gap-4`} disabled={locked}>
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
      <div className="mt-3 grid max-w-xl gap-2">
        <Alerts problems={problems} />
        {saved && (
          <Notice tone="ok" role="status">
            {t("saved", { name: saved })}
          </Notice>
        )}
      </div>
    </section>
  );
}

function Tasks({ userId, trade }: { userId: number; trade: TradeResponse }) {
  const t = useTranslations("admin");
  const name = useName();
  const tasks = useOnline<TaskResponse[]>(userId, `/api/v1/trades/${encodeURIComponent(trade.code)}/tasks`);
  const [editing, setEditing] = useState<number | null>(null);
  // Kept untranslated, so that it follows a change of language.
  const [done, setDone] = useState<Done | null>(null);
  const [created, setCreated] = useState(0);
  const { sending } = useSaving();

  if (tasks.data === null) return <LoadFailed retry={tasks.reload} />;
  if (!tasks.data) return <Loading inline />;
  const list = tasks.data;

  return (
    <section className={PART}>
      <h2 className={H2}>{t("tasksIn", { name: name(trade) })}</h2>
      {done && (
        <Notice tone="ok" role="status" className="mt-3">
          {t(done.key, { name: name(done.what) })}
        </Notice>
      )}
      {list.length === 0 && <p className="mt-3 text-muted">{t("noTasks")}</p>}
      <ul className={`mt-4 ${list.length > 0 ? ROWS : ""}`}>
        {list.map((task) => (
          <li key={task.id} className={`${ROW} grid gap-2`}>
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <strong className="font-display text-lg font-bold">{name(task)}</strong>
              {task.safetyCritical && (
                <Badge tone="danger">
                  <AlertIcon className="size-4 shrink-0" />
                  {t("safetyCritical")}
                </Badge>
              )}
            </div>
            <p className="text-sm text-muted wrap-anywhere">
              {t("codeValue", { code: task.code })}
              <br />
              {t("difficultyValue", { value: String(task.difficulty) })}
              {task.nosCode && (
                <>
                  <br />
                  {t("nosCodeValue", { code: task.nosCode })}
                </>
              )}
            </p>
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
              <Button
                variant="secondary"
                size="compact"
                disabled={sending}
                className="justify-self-start"
                onClick={() => {
                  setEditing(task.id);
                  setDone(null);
                }}
              >
                <PencilIcon className="size-5 shrink-0" />
                {t("editTask")}
              </Button>
            )}
          </li>
        ))}
      </ul>
      <h3 className="mt-8 text-lg">{t("newTask", { name: name(trade) })}</h3>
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
    <form method="post" noValidate onSubmit={submit} className="mt-3 max-w-xl">
      {/* Nothing can change while a save is out: the form closes on its answer. */}
      <fieldset className={`${PLAIN_FIELDSET} grid gap-5`} disabled={locked}>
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
        <Choice
          type="checkbox"
          checked={fields.safetyCritical}
          onChange={(e) => set({ safetyCritical: e.target.checked })}
        >
          {t("safetyCritical")}
        </Choice>
        <Input
          label={t("nosCode")}
          value={fields.nosCode}
          maxLength={30}
          onChange={(e) => set({ nosCode: e.target.value })}
          problems={only(problems, "nosCode")}
        />
        <RubricEditor draft={rubric} onChange={setRubric} problems={only(problems, ...RUBRIC)} />
        <Alerts problems={problems.filter((p) => !FIELDS.includes(p))} />
        <div className="flex flex-wrap gap-3">
          <Button variant="primary" type="submit">
            <SaveIcon className="size-5 shrink-0" />
            {t(sending ? "saving" : creating ? "createTask" : "save")}
          </Button>
          {onCancel && (
            <Button variant="secondary" onClick={onCancel}>
              <CloseIcon className="size-5 shrink-0" />
              {t("cancel")}
            </Button>
          )}
        </div>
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
    <fieldset className="m-0 grid min-w-0 gap-4 rounded-lg border border-line bg-surface p-4">
      <legend className="px-1 font-display text-lg font-bold">{t("rubric")}</legend>
      {draft.rows.length === 0 && <p className="text-muted">{t("rubricNone")}</p>}
      {draft.rows.map((row, index) => (
        // Ids are unique (the server checks), and stay with their row when it moves.
        <fieldset key={String(row.id)} className="m-0 grid min-w-0 gap-3 border-0 border-t border-line p-0 pt-3">
          <legend className="float-left mb-1 p-0 font-semibold">{t("rubricItem", { id: String(row.id) })}</legend>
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
          <div className="flex flex-wrap gap-2">
            <Button
              variant="secondary"
              size="compact"
              disabled={index === 0}
              onClick={() => onChange(moveRow(draft, index, -1))}
            >
              <ChevronUpIcon className="size-5 shrink-0" />
              {t("moveUp")}
            </Button>
            <Button
              variant="secondary"
              size="compact"
              disabled={index === last}
              onClick={() => onChange(moveRow(draft, index, 1))}
            >
              <ChevronDownIcon className="size-5 shrink-0" />
              {t("moveDown")}
            </Button>
            <Button variant="danger" size="compact" onClick={() => onChange(removeRow(draft, index))}>
              <TrashIcon className="size-5 shrink-0" />
              {t("removeItem")}
            </Button>
          </div>
        </fieldset>
      ))}
      <Alerts problems={problems} />
      <Button variant="secondary" onClick={() => onChange(addRow(draft))} className="justify-self-start">
        <PlusIcon className="size-5 shrink-0" />
        {t("addItem")}
      </Button>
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
    <section aria-labelledby="new-trade" className={PART}>
      <h2 id="new-trade" className={H2}>
        {t("newTrade")}
      </h2>
      {added && (
        <Notice tone="ok" role="status" className="mt-3 max-w-xl">
          {t("added", { name: name(added) })}
        </Notice>
      )}
      <form method="post" noValidate onSubmit={submit} className="mt-4 max-w-xl">
        <fieldset className={`${PLAIN_FIELDSET} grid gap-5`} disabled={locked}>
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
          <Button variant="primary" type="submit">
            <PlusIcon className="size-5 shrink-0" />
            {t(sending ? "saving" : "createTrade")}
          </Button>
        </fieldset>
      </form>
    </section>
  );
}
