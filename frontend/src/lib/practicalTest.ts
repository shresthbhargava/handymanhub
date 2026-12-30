import { ApiError } from "./api/errors";
import type { PracticalTestDto, PracticalTestRequest } from "./api/types";
import type messages from "@/i18n/messages/en.json";

export type AssessorProblem = keyof (typeof messages)["assessor"]["problems"];

/** The backend's limit on notes (@Size(max = 1000)), counted as it counts: UTF-16 units. */
export const NOTES_MAX = 1000;

// Hindi keyboards may type Devanagari digits; they mean the same numbers.
const DEVANAGARI_DIGITS = /[०-९]/g;
const toAsciiDigits = (text: string) => text.replace(DEVANAGARI_DIGITS, (d) => String(d.charCodeAt(0) - 0x966));

/**
 * Whole marks from 0 to 100, as typed. Digits only: no sign, decimal point,
 * exponent or other trick a number parser would let through.
 */
export function parseScore(typed: string): { score: number } | { problem: AssessorProblem } {
  const text = toAsciiDigits(typed.trim());
  if (text === "") return { problem: "scoreMissing" };
  if (!/^\d+$/.test(text)) return { problem: "scoreWhole" };
  if (!/^\d{1,3}$/.test(text) || Number(text) > 100) return { problem: "scoreRange" };
  return { score: Number(text) };
}

// What <input type="datetime-local"> gives: a wall time with no zone.
const LOCAL_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d{1,3})?)?$/;

/**
 * The instant a datetime-local value means in the browser's zone, or null if
 * it isn't one. A date-time with no offset is local time to `new Date`.
 */
export function toInstant(local: string): string | null {
  if (!LOCAL_TIME.test(local)) return null;
  const date = new Date(local);
  if (Number.isNaN(date.getTime())) return null;
  // "2026-02-31" rolls over to March: refuse a day the calendar doesn't have.
  if (Number(local.slice(8, 10)) !== date.getDate()) return null;
  return date.toISOString();
}

const pad = (n: number) => String(n).padStart(2, "0");

/** The local wall time of `date`, cut to the minute, as datetime-local wants it. Never after `date`. */
export function localMinute(date: Date): string {
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}`
  );
}

export type PracticalFields = {
  workerProfileId: string;
  taskId: string;
  /** The current list the chosen task is on; "" when it is on none. */
  listId: string;
  score: string;
  conductedAt: string;
  notes: string;
};

/** The request to send, or everything wrong with the form, in the order it is shown. */
export function checkPracticalTest(
  fields: PracticalFields,
  now: Date,
): { request: PracticalTestRequest } | { problems: AssessorProblem[] } {
  const problems: AssessorProblem[] = [];
  if (!/^\d+$/.test(fields.workerProfileId)) problems.push("worker");
  if (!/^\d+$/.test(fields.taskId) || !/^\d+$/.test(fields.listId)) problems.push("task");
  const score = parseScore(fields.score);
  if ("problem" in score) problems.push(score.problem);
  const conductedAt = toInstant(fields.conductedAt);
  // The server refuses a future time too; this says so before sending.
  if (!conductedAt) problems.push("when");
  else if (new Date(conductedAt).getTime() > now.getTime()) problems.push("future");
  const notes = fields.notes.trim();
  if (notes.length > NOTES_MAX) problems.push("notesLong");

  if (problems.length > 0 || "problem" in score || !conductedAt) return { problems };
  return {
    request: {
      workerProfileId: Number(fields.workerProfileId),
      taskId: Number(fields.taskId),
      listId: Number(fields.listId),
      score: score.score,
      conductedAt,
      notes: notes === "" ? null : notes,
    },
  };
}

const FIELDS: Record<string, AssessorProblem> = {
  workerProfileId: "worker",
  taskId: "task",
  listId: "listChanged",
  score: "scoreRange",
  conductedAt: "when",
  notes: "notesLong",
};

// The server's messages are English, for developers: they only pick ours.
const MESSAGES: [RegExp, AssessorProblem][] = [
  [/^conductedAt cannot be in the future$/, "future"],
  [/^Unknown worker$/, "unknownWorker"],
  [/^Unknown task$/, "unknownTask"],
  [/^Worker has no active consent$/, "noConsent"],
  // The practical-test list changed after the page loaded it.
  [/^Practical test list .*: reload$|^Task is not on the practical test list: reload$/, "listChanged"],
  [/^Practical test list is not frozen/, "listChanged"],
  [/^Unknown practical test list$/, "listChanged"],
  [/^conductedAt is before the practical test list was frozen$/, "beforeList"],
];

/**
 * The message keys (assessor.problems.*) for a failed save. A refusal (4xx,
 * 401 included) saved nothing; with no answer, or a server error, the result
 * may have landed.
 */
export function practicalProblemsFrom(e: unknown): AssessorProblem[] {
  if (!(e instanceof ApiError)) return ["unsure"];
  const body = (e.body ?? {}) as { message?: unknown; fieldErrors?: Record<string, string> };
  if (e.status === 400 && body.fieldErrors) {
    return [...new Set(Object.keys(body.fieldErrors).map((field) => FIELDS[field] ?? "invalid"))];
  }
  if (e.status === 400 || e.status === 409) {
    const known = MESSAGES.find(([pattern]) => pattern.test(String(body.message)));
    if (known) return [known[1]];
    return [e.status === 400 ? "invalid" : "conflict"];
  }
  // Refused before it was looked at: nothing was saved.
  if (e.status === 401) return ["loginAgain"];
  if (e.status === 403) return ["forbidden"];
  if (e.status === 404) return ["notFound"];
  return ["unsure"];
}

/** Latest test first; of two at the same time, the later record. The server sends oldest first. */
export function newestFirst(tests: PracticalTestDto[]): PracticalTestDto[] {
  return [...tests].sort(
    (a, b) => new Date(b.conductedAt).getTime() - new Date(a.conductedAt).getTime() || b.id - a.id,
  );
}
