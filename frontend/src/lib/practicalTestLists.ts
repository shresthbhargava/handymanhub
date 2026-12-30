import { ApiError } from "./api/errors";
import type { PracticalTestListDto } from "./api/types";
import type messages from "@/i18n/messages/en.json";

export type ListProblem = keyof (typeof messages)["admin"]["lists"]["problems"];

/** The server's limit on a freeze's reason (@Size(max = 500)). */
export const REASON_MAX = 500;

export const currentOf = (lists: PracticalTestListDto[]) => lists.find((list) => list.current) ?? null;
export const draftOf = (lists: PracticalTestListDto[]) => lists.find((list) => list.frozenAt === null) ?? null;

/** The next draft's version: one more than the highest so far. */
export const nextVersion = (lists: PracticalTestListDto[]) => Math.max(0, ...lists.map((list) => list.version)) + 1;

/**
 * Freezing the next version while tests are recorded under the current one ends
 * that cohort: the server asks for a confirmation and a reason then.
 */
export function freezeNeedsConfirm(lists: PracticalTestListDto[]): boolean {
  const current = currentOf(lists);
  return current !== null && current.testCount > 0;
}

/** The freeze's body, or what stops it being sent. */
export function freezeRequest(
  needsConfirm: boolean,
  confirmed: boolean,
  reason: string,
): { body: { confirm?: true; reason?: string } } | { problems: ListProblem[] } {
  if (!needsConfirm) return { body: {} };
  const problems: ListProblem[] = [];
  if (!confirmed) problems.push("confirm");
  const trimmed = reason.trim();
  if (trimmed === "" || trimmed.length > REASON_MAX) problems.push("reason");
  return problems.length > 0 ? { problems } : { body: { confirm: true, reason: trimmed } };
}

/** True when the ticked tasks are not the ones the draft has saved. */
export function tasksChanged(draft: PracticalTestListDto, chosen: ReadonlySet<number>): boolean {
  const saved = new Set(draft.tasks.map((task) => task.taskId));
  return saved.size !== chosen.size || [...chosen].some((id) => !saved.has(id));
}

// The server's messages are English, for developers: they only pick ours.
const MESSAGES: [RegExp, ListProblem][] = [
  [/already has a draft practical test list/, "draftExists"],
  [/is frozen and cannot change|is already frozen/, "frozen"],
  [/^An empty practical test list cannot be frozen$/, "empty"],
  [/is not in (the list's trade|trade )/, "otherTrade"],
  [/ends that cohort/, "needsConfirm"],
];

/** The message keys (admin.lists.problems.*) for a failed request. */
export function listProblemsFrom(e: unknown): ListProblem[] {
  if (!(e instanceof ApiError)) return ["network"];
  const message = String((e.body as { message?: unknown } | null)?.message);
  if (e.status === 400 || e.status === 409) {
    const known = MESSAGES.find(([pattern]) => pattern.test(message));
    return [known ? known[1] : e.status === 400 ? "invalid" : "conflict"];
  }
  if (e.status === 403) return ["forbidden"];
  if (e.status === 404) return ["notFound"];
  return ["network"];
}
