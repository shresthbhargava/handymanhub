import { ApiError } from "./api/errors";
import type { TradeResponse } from "./api/types";
import { problemsFrom, type Problem } from "./onboarding";

// ---- The rubric: the 1A array of {id, textEn, textHi} ----

/** The server allows an id that is text or a whole number, and compares them as text. */
export type RubricId = string | number;
/** Any other keys an item was given through the API are carried through untouched. */
export type RubricRow = { id: RubricId; textEn: string; textHi: string; [other: string]: unknown };
/** The rows being edited, and the number the next new id gets. */
export type RubricDraft = { rows: RubricRow[]; next: number };

const usableId = (id: unknown): id is RubricId =>
  (typeof id === "string" && id.trim() !== "") || Number.isInteger(id);
const text = (value: unknown) => (typeof value === "string" ? value : "");

/** The task's rubric with its ids exactly as stored; empty if it has none that can be read. */
export function readRubric(rubricJson: string | null): RubricRow[] {
  try {
    const items: unknown = JSON.parse(rubricJson ?? "[]");
    if (!Array.isArray(items)) return [];
    return items
      .filter((item) => usableId(item?.id))
      .map((item) => ({ ...item, id: item.id, textEn: text(item.textEn), textHi: text(item.textHi) }));
  } catch {
    return [];
  }
}

const GENERATED = /^r(\d+)$/;

export function startRubric(rubricJson: string | null): RubricDraft {
  const rows = readRubric(rubricJson);
  const numbers = rows.map(({ id }) => GENERATED.exec(String(id))?.[1]).filter((n) => n !== undefined);
  return { rows, next: Math.max(0, ...numbers.map(Number)) + 1 };
}

/** A blank row with a new id. next only grows, so an id removed in this edit is not given out again. */
export function addRow({ rows, next }: RubricDraft): RubricDraft {
  return { rows: [...rows, { id: `r${next}`, textEn: "", textHi: "" }], next: next + 1 };
}

export function removeRow(draft: RubricDraft, index: number): RubricDraft {
  return { ...draft, rows: draft.rows.filter((_, i) => i !== index) };
}

/** Swaps the row with its neighbour; ids go with their rows. */
export function moveRow(draft: RubricDraft, index: number, by: -1 | 1): RubricDraft {
  const to = index + by;
  if (to < 0 || to >= draft.rows.length) return draft;
  const rows = [...draft.rows];
  [rows[index], rows[to]] = [rows[to], rows[index]];
  return { ...draft, rows };
}

export function updateRow(
  draft: RubricDraft,
  index: number,
  change: Partial<Pick<RubricRow, "textEn" | "textHi">>,
): RubricDraft {
  return { ...draft, rows: draft.rows.map((row, i) => (i === index ? { ...row, ...change } : row)) };
}

/** What stops these rows being saved: the server's rules, and at least one row. */
export function rubricProblems(rows: RubricRow[]): Problem[] {
  const problems: Problem[] = [];
  if (rows.length === 0) problems.push("rubricEmpty");
  if (rows.some((row) => row.textEn.trim() === "" || row.textHi.trim() === "")) problems.push("rubricText");
  if (new Set(rows.map(({ id }) => String(id))).size !== rows.length) problems.push("rubricDuplicate");
  return problems;
}

/** The rows as the server stores them, with any keys the editor doesn't know. */
export function rubricJsonOf(rows: RubricRow[]): string {
  return JSON.stringify(rows.map((row) => ({ ...row, textEn: row.textEn.trim(), textHi: row.textHi.trim() })));
}

/** False when the rows say what they said at the start, however they were edited in between. */
export function rubricChanged(initial: RubricRow[], rows: RubricRow[]): boolean {
  return rubricJsonOf(initial) !== rubricJsonOf(rows);
}

// ---- Trades and tasks ----

const CODE = /^[A-Z][A-Z0-9_]{1,59}$/;
const MAX_TRADE_CODE = 40;

export type TradeFields = { code: string; nameEn: string; nameHi: string };

// As TradeRequestDto: an English name in Latin letters, a Hindi one with Devanagari in it.
const NAME_EN = /^[A-Za-z][A-Za-z0-9 &()/.,'-]*$/;
const NAME_HI = /^(?=.*[\u0900-\u097F])[\u0900-\u097F\u200C\u200DA-Za-z0-9 &()/.,'-]+$/;
const goodName = (name: string, pattern: RegExp) => {
  const tidy = tidyName(name);
  return tidy.length >= 2 && tidy.length <= 100 && pattern.test(tidy);
};

/** What the server stores: NFC, single spaces, none around. */
export const tidyName = (name: string) => name.normalize("NFC").trim().replace(/\s+/g, " ");

export function tradeProblems({ code, nameEn, nameHi }: TradeFields): Problem[] {
  const problems: Problem[] = [];
  if (!CODE.test(code) || code.length > MAX_TRADE_CODE) problems.push("code");
  if (!goodName(nameEn, NAME_EN)) problems.push("nameEn");
  if (!goodName(nameHi, NAME_HI)) problems.push("nameHi");
  return problems;
}

/** A trade code made from its English name: capitals, digits and _, starting with a letter. */
export function codeFromName(nameEn: string): string {
  const words = nameEn
    .normalize("NFKD")
    .replace(/[^ -~]/g, "")
    .toUpperCase()
    .split(/[^A-Z0-9]+/)
    .filter(Boolean);
  if (words.length === 0) return "";
  const code = (/^[A-Z]/.test(words[0]) ? "" : "T_") + words.join("_");
  return code.slice(0, MAX_TRADE_CODE).replace(/_+$/, "");
}

/** The trade a 409 says is already there, if it names one. */
export function existingTrade(e: unknown): TradeResponse | null {
  if (!(e instanceof ApiError) || e.status !== 409) return null;
  const existing = (e.body as { existing?: TradeResponse } | null)?.existing;
  return existing && typeof existing.id === "number" ? existing : null;
}

/** As the form holds them: difficulty is the chosen option's value. */
export type TaskFields = {
  code: string;
  nameEn: string;
  nameHi: string;
  difficulty: string;
  safetyCritical: boolean;
  nosCode: string;
};

/** creating: the code is only sent, and so only checked, for a new task. */
export function taskProblems(fields: TaskFields, creating: boolean): Problem[] {
  const problems: Problem[] = [];
  if (creating && !CODE.test(fields.code)) problems.push("code");
  if (fields.nameEn.trim() === "") problems.push("nameEn");
  if (fields.nameHi.trim() === "") problems.push("nameHi");
  if (!/^[1-5]$/.test(fields.difficulty)) problems.push("difficulty");
  return problems;
}

/**
 * The body of POST /admin/trades/{code}/tasks or PUT /admin/tasks/{id}. The PUT
 * replaces the task: the NOS code must be sent back or it is cleared. A rubric
 * left out is kept, so it is sent only when given.
 */
export function taskRequest(fields: TaskFields, creating: boolean, rubricJson?: string) {
  const nosCode = fields.nosCode.trim();
  return {
    ...(creating && { code: fields.code }),
    nameEn: fields.nameEn.trim(),
    nameHi: fields.nameHi.trim(),
    difficulty: Number(fields.difficulty),
    safetyCritical: fields.safetyCritical,
    nosCode: nosCode === "" ? null : nosCode,
    ...(rubricJson !== undefined && { rubricJson }),
  };
}

/** The message keys (admin.problems.*) for a failed catalogue request. */
export function catalogueProblemsFrom(e: unknown): Problem[] {
  // The shared mapping knows the catalogue's fields and messages; only its 404 is about workers.
  return problemsFrom(e).map((problem) => (problem === "notFound" ? "catalogueNotFound" : problem));
}
