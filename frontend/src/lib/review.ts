import type { ApiClient } from "./api/client";
import { ApiError, classify } from "./api/errors";
import type { AssessmentRequestDto, Decision, QueueItemDto } from "./api/types";

export const MAX_COMMENT_LENGTH = 1000;

export const needsRating = (decision: Decision | null) => decision === "APPROVED";
export const needsComment = (decision: Decision | null) => decision === "REJECTED" || decision === "NEEDS_MORE";

/** What the mentor has entered so far. */
export type ReviewDraft = {
  decision: Decision | null;
  rating: number | null;
  confidence: number | null;
  comment: string;
  /** Rubric item id → ticked. */
  checks: Record<string, boolean>;
};

export type Problem = "decision" | "rating" | "confidence" | "commentRequired" | "commentTooLong";

/** What stops this draft being sent: the server's rules, checked on the phone. */
export function problemsOf({ decision, rating, confidence, comment }: ReviewDraft): Problem[] {
  const length = comment.trim().length;
  const problems: Problem[] = [];
  if (!decision) problems.push("decision");
  if (needsRating(decision) && rating === null) problems.push("rating");
  if (confidence === null) problems.push("confidence");
  if (needsComment(decision) && length === 0) problems.push("commentRequired");
  if (length > MAX_COMMENT_LENGTH) problems.push("commentTooLong");
  return problems;
}

export type RubricItem = { id: string; textEn: string; textHi: string };

/**
 * The task's checklist; empty if it has none that can be read. A whole-number id
 * is read as text: the server allows one, and keys rubricScores by its text.
 */
export function parseRubric(rubricJson: string | null): RubricItem[] {
  try {
    const items: unknown = JSON.parse(rubricJson ?? "[]");
    if (!Array.isArray(items)) return [];
    return items
      .filter((item) => typeof item?.id === "string" || Number.isInteger(item?.id))
      .map((item) => ({ ...item, id: String(item.id) }));
  } catch {
    return [];
  }
}

/** For a draft that problemsOf finds nothing wrong with. */
export function requestOf(draft: ReviewDraft, rubric: RubricItem[]): AssessmentRequestDto {
  const decision = draft.decision!;
  const comment = draft.comment.trim();
  return {
    decision,
    ...(needsRating(decision) && { rating: draft.rating }),
    confidence: draft.confidence!,
    ...(rubric.length > 0 && {
      rubricScores: Object.fromEntries(rubric.map(({ id }) => [id, draft.checks[id] === true])),
    }),
    ...(comment && { comment }),
  };
}

const messageOf = (e: ApiError) => (e.body as { message?: unknown } | null)?.message;

export type Notice = "sent" | "notSent" | "withdrawn" | "alreadyAssessed" | "notAssigned" | "ownCapture" | "refused";

/** Why this item can't be assessed any more (409 or 403), else null. */
export function returnNotice(e: unknown): Notice | null {
  if (!(e instanceof ApiError) || (e.status !== 409 && e.status !== 403)) return null;
  const message = String(messageOf(e));
  if (message === "Evidence was withdrawn") return "withdrawn";
  if (message.startsWith("Already assessed")) return "alreadyAssessed";
  if (message === "You are not assigned to this evidence") return "notAssigned";
  if (message === "You cannot assess evidence you captured") return "ownCapture";
  return "refused";
}

/** Which of the app's own messages to show for any other failed send. */
export function sendProblem(e: unknown): Problem | "rejected" | "network" {
  if (!(e instanceof ApiError) || classify(e) !== "permanent") return "network";
  const message = String(messageOf(e));
  if (message.startsWith("comment is required")) return "commentRequired";
  if ((e.body as { fieldErrors?: { comment?: string } } | null)?.fieldErrors?.comment) return "commentTooLong";
  if (message === "rating is required for APPROVED") return "rating";
  return "rejected";
}

/** Soonest due first. The sort is stable, so ties keep the server's order. */
export function sortByDue(items: QueueItemDto[]): QueueItemDto[] {
  return [...items].sort((a, b) => Date.parse(a.dueAt) - Date.parse(b.dueAt));
}

// The last queue fetched, in memory only, and whose it is: a phone may be shared.
let cache: { userId: number; items: QueueItemDto[] } | null = null;

/** The mentor's queue, soonest due first. */
export async function fetchQueue(api: ApiClient, userId: number): Promise<QueueItemDto[]> {
  const items = sortByDue(
    await api.request<QueueItemDto[]>("GET", "/api/v1/assessments/queue", undefined, {
      asUser: userId,
      timeoutMs: 30_000,
    }),
  );
  cache = { userId, items };
  return items;
}

export function cachedItem(userId: number, evidenceId: string): QueueItemDto | undefined {
  return cache?.userId === userId ? cache.items.find((item) => item.evidenceId === evidenceId) : undefined;
}

// Something to tell a mentor on their queue screen, and whose it is, as the cache is.
let notice: { userId: number; notice: Notice } | null = null;
const listeners = new Set<() => void>();

export function setNotice(userId: number, next: Notice): void {
  notice = { userId, notice: next };
  listeners.forEach((listener) => listener());
}

/** This mentor's notice, which is then forgotten. */
export function takeNotice(userId: number): Notice | null {
  if (notice?.userId !== userId) return null;
  const taken = notice.notice;
  notice = null;
  return taken;
}

export function clearNotice(): void {
  notice = null;
}

/** Calls cb when a notice is set: it may arrive after the queue screen is up. */
export function onNotice(cb: () => void): () => void {
  listeners.add(cb);
  return () => {
    listeners.delete(cb);
  };
}

/** Done with this item: it leaves the cache. */
export function forgetItem(evidenceId: string): void {
  if (cache) cache.items = cache.items.filter((item) => item.evidenceId !== evidenceId);
}
