import { ApiError } from "./api/errors";
import type { AssessmentBacklogDto, MentorSummary } from "./api/types";
import { problemsFrom, type Problem } from "./onboarding";

// ---- Assessment backlog ----

/** The runbook's section on unassigned evidence. The anchor is kept stable for it. */
export const RUNBOOK_UNASSIGNED =
  "https://github.com/shresthbhargava/handymanhub/blob/main/docs/runbook.md#unassigned-evidence";

/** The runbook's section on the collusion report. The anchor is kept stable for it. */
export const RUNBOOK_COLLUSION =
  "https://github.com/shresthbhargava/handymanhub/blob/main/docs/runbook.md#collusion-report";

type Open = AssessmentBacklogDto["open"][number];

/**
 * Overdue first, as the server's flag says (only it knows the time), then soonest due.
 * The sort is stable, so ties keep the server's order.
 */
export function overdueFirst(items: Open[]): Open[] {
  return [...items].sort((a, b) => Number(b.overdue) - Number(a.overdue) || Date.parse(a.dueAt) - Date.parse(b.dueAt));
}

/** A mentor missing from the list (one added since it was loaded) is shown by their id. */
export function mentorName(mentors: MentorSummary[], mentorProfileId: number): string {
  return mentors.find((m) => m.mentorProfileId === mentorProfileId)?.name ?? String(mentorProfileId);
}

// ---- Exports ----

export type ExportKind = "competency" | "ratings" | "bias-model";

/** The server names its files with underscores: bias-model is bias_model.csv. */
export function exportPath(kind: ExportKind): string {
  return `/api/v1/pilot/export/${kind.replace("-", "_")}.csv`;
}

/** hunarsetu-<kind>-<yyyy-mm-dd>.csv, by the phone's own date. */
export function exportFileName(kind: ExportKind, now = new Date()): string {
  const two = (n: number) => String(n).padStart(2, "0");
  return `hunarsetu-${kind}-${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}.csv`;
}

/** How long the browser gets to start reading the file before its URL goes. */
const REVOKE_AFTER_MS = 1_000;

/** Saves the file through a link to it, then lets the browser free it. */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName;
  link.hidden = true;
  document.body.append(link);
  try {
    link.click();
  } finally {
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), REVOKE_AFTER_MS);
  }
}

/** The server's answer when PILOT_EXPORT_KEY is unset (Pseudonymiser.requireKey). */
const NOT_CONFIGURED = /^PILOT_EXPORT_KEY is not configured/;

/**
 * What to say about a failed export. Only the server's own missing-key answer
 * means "not set up"; any other 503 (a gateway, a restart) may pass.
 */
export function exportProblem(e: unknown): "exportNotConfigured" | "exportUnavailable" | Problem {
  if (e instanceof ApiError && e.status === 503) {
    const message = (e.body as { message?: unknown } | null)?.message;
    return typeof message === "string" && NOT_CONFIGURED.test(message) ? "exportNotConfigured" : "exportUnavailable";
  }
  return problemsFrom(e)[0];
}

// ---- Weekly operations report ----

export const REPORT_DAYS = [7, 14, 30] as const;
export type ReportDays = (typeof REPORT_DAYS)[number];

/** hunarsetu-ops-report-<days>d-<yyyy-mm-dd>.csv, by the phone's own date. */
export function reportFileName(days: ReportDays, now = new Date()): string {
  const two = (n: number) => String(n).padStart(2, "0");
  return `hunarsetu-ops-report-${days}d-${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}.csv`;
}

/** Hours to one decimal; null (no median) stays null, so it is never shown as 0. */
export const hoursText = (hours: number | null): string | null => (hours === null ? null : hours.toFixed(1));

// ---- Competency ----

export const decimals = (value: number, digits: number) => value.toFixed(digits);

/**
 * A term's bias-corrected rating, with the raw one in brackets when the two
 * differ as shown. Only an admin's explanation carries rawRating.
 */
export function correctedRating(rating: number, rawRating: number | undefined): string {
  const shown = decimals(rating, 3);
  if (rawRating === undefined) return shown;
  const raw = decimals(rawRating, 3);
  return raw === shown ? shown : `${shown} (${raw})`;
}

/** Whole days old; never below 0, whatever the clocks did. */
export const ageInDays = (days: number) => String(Math.max(0, Math.floor(days)));
