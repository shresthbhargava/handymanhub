import { CUSTOMER_FIND } from "./customerHome";

/** GET /api/v1/workers/find's sorts. */
export const SORTS = ["BEST_RATED", "PRICE_LOW", "PRICE_HIGH", "MOST_VERIFIED"] as const;
export type SearchSort = (typeof SORTS)[number];

/** The customer-rating filter: any rating, or at least 3 or 4 out of 5. */
export const MIN_RATINGS = [3, 4] as const;
export type MinRating = (typeof MIN_RATINGS)[number];

/** The most a daily rate may be (the server's DailyRateRequestDto). */
export const MAX_RATE = 20_000;

/**
 * Where the work is: a whole PIN code, a PIN code's first digits (3 to 5: the
 * PIN codes nearby), or a place name. The server matches a place name against
 * onboarded workers' districts, the only area field a listing has.
 */
export type Where =
  | { kind: "anywhere" }
  | { kind: "pincode"; pincode: string }
  | { kind: "prefix"; prefix: string }
  | { kind: "area"; area: string };

export type WhereProblem = "pincodeDigits" | "areaShort" | "areaLetters";

/** What was typed in the "PIN code or area" box; empty is anywhere. */
export function readWhere(input: string): Where | { kind: "invalid"; problem: WhereProblem } {
  const text = input.trim().replace(/\s+/g, " ");
  if (text === "") return { kind: "anywhere" };
  const digits = text.replace(/\s/g, "");
  if (/^\d+$/.test(digits)) {
    if (digits.length === 6) return { kind: "pincode", pincode: digits };
    if (digits.length >= 3 && digits.length <= 5) return { kind: "prefix", prefix: digits };
    return { kind: "invalid", problem: "pincodeDigits" };
  }
  if (text.length < 2) return { kind: "invalid", problem: "areaShort" };
  // As the server takes it: letters (any script), spaces, dots, apostrophes, hyphens; at most 60.
  if (text.length > 60 || !/^[\p{L}\p{M} .'-]+$/u.test(text)) return { kind: "invalid", problem: "areaLetters" };
  return { kind: "area", area: text };
}

/** The text a Where is typed as. */
export function whereText(where: Where): string {
  if (where.kind === "pincode") return where.pincode;
  if (where.kind === "prefix") return where.prefix;
  if (where.kind === "area") return where.area;
  return "";
}

export type Filters = {
  /** A skill's id from /api/v1/skills; undefined for every trade. */
  skillId?: number;
  where: Where;
  minRate?: number;
  maxRate?: number;
  minRating?: MinRating;
  verifiedOnly: boolean;
  sort: SearchSort;
};

export const NO_FILTERS: Filters = { where: { kind: "anywhere" }, verifiedOnly: false, sort: "BEST_RATED" };

const wholeNumber = (value: string | null): number | undefined => {
  if (value === null || !/^\d{1,5}$/.test(value)) return undefined;
  const number = Number(value);
  return number <= MAX_RATE ? number : undefined;
};

/**
 * The search in the find screen's address. The services home sends `skill`
 * (an id), `trade` (a skill's English name, for when it did not know the id),
 * `pincode` or `area`; the screen itself adds the filters. Anything it cannot
 * read is left out rather than guessed.
 */
export function readFindParams(params: URLSearchParams, skills: readonly { id: number; name: string }[]): Filters {
  const skillParam = params.get("skill");
  const byId = skills.find((skill) => String(skill.id) === skillParam);
  const tradeName = params.get("trade")?.trim().toLowerCase();
  const byName = tradeName ? skills.find((skill) => skill.name.trim().toLowerCase() === tradeName) : undefined;
  const pincode = params.get("pincode");
  const area = params.get("area");
  const where = readWhere(pincode ?? area ?? "");
  const minRating = Number(params.get("minRating"));
  const sort = params.get("sort");
  const minRate = wholeNumber(params.get("minRate"));
  const maxRate = wholeNumber(params.get("maxRate"));
  const rangeOk = minRate === undefined || maxRate === undefined || minRate <= maxRate;
  return {
    skillId: (byId ?? byName)?.id,
    where: where.kind === "invalid" ? { kind: "anywhere" } : where,
    minRate: rangeOk ? minRate : undefined,
    maxRate: rangeOk ? maxRate : undefined,
    minRating: (MIN_RATINGS as readonly number[]).includes(minRating) ? (minRating as MinRating) : undefined,
    verifiedOnly: params.get("verified") === "1",
    sort: (SORTS as readonly string[]).includes(sort ?? "") ? (sort as SearchSort) : "BEST_RATED",
  };
}

// A PIN code's first digits go as `area`: the server reads digits there as a prefix.
function whereParams(where: Where, params: URLSearchParams) {
  if (where.kind === "pincode") params.set("pincode", where.pincode);
  if (where.kind === "prefix") params.set("area", where.prefix);
  if (where.kind === "area") params.set("area", where.area);
}

/** GET /api/v1/workers/find's query for these filters and page. */
export function findQuery(filters: Filters, page = 0): string {
  const params = new URLSearchParams();
  if (filters.skillId !== undefined) params.set("skillId", String(filters.skillId));
  whereParams(filters.where, params);
  if (filters.minRate !== undefined) params.set("minRate", String(filters.minRate));
  if (filters.maxRate !== undefined) params.set("maxRate", String(filters.maxRate));
  if (filters.minRating !== undefined) params.set("minRating", String(filters.minRating));
  if (filters.verifiedOnly) params.set("verifiedOnly", "true");
  params.set("sort", filters.sort);
  if (page > 0) params.set("page", String(page));
  return params.toString();
}

/** The find screen's own address for these filters: the way back from a profile finds them again. */
export function findAddress(filters: Filters): string {
  const params = new URLSearchParams();
  if (filters.skillId !== undefined) params.set("skill", String(filters.skillId));
  whereParams(filters.where, params);
  if (filters.minRate !== undefined) params.set("minRate", String(filters.minRate));
  if (filters.maxRate !== undefined) params.set("maxRate", String(filters.maxRate));
  if (filters.minRating !== undefined) params.set("minRating", String(filters.minRating));
  if (filters.verifiedOnly) params.set("verified", "1");
  if (filters.sort !== "BEST_RATED") params.set("sort", filters.sort);
  const query = params.toString();
  return query ? `${CUSTOMER_FIND}?${query}` : CUSTOMER_FIND;
}

/** Whether any filter beyond the trade and the place is set: the empty state offers to clear them. */
export function hasNarrowingFilters(filters: Filters): boolean {
  return (
    filters.minRate !== undefined ||
    filters.maxRate !== undefined ||
    filters.minRating !== undefined ||
    filters.verifiedOnly
  );
}

/** A wider place to try when nobody is found: a PIN code's first three digits, the PIN codes nearby. */
export function widerWhere(where: Where): Where | null {
  if (where.kind === "pincode") return { kind: "prefix", prefix: where.pincode.slice(0, 3) };
  if (where.kind === "prefix" && where.prefix.length > 3) return { kind: "prefix", prefix: where.prefix.slice(0, 3) };
  if (where.kind === "area") return { kind: "anywhere" };
  return null;
}

/** WorkerSearchResultDto: one worker with one trade. */
export type WorkerCardData = {
  workerId: number;
  workerName: string;
  skillId: number;
  skillName: string;
  skillCategory: string;
  pincode: string | null;
  experienceYears: number | null;
  /** ₹ a day, set by an admin; null when not set. */
  dailyRate: number | null;
  /** What customers said: null with no reviews. Never mixed with the mentors' check. */
  averageRating: number | null;
  totalReviews: number;
  /** What mentors checked: see MentorCheckedWork on the server. */
  mentorVerified: boolean;
  /** Mentor-checked jobs in this trade; null unless verified. */
  mentorCheckedJobs: number | null;
};

export type WorkerPage = {
  content: WorkerCardData[];
  pageNumber: number;
  totalElements: number;
  last: boolean;
};

/** Two letters for the avatar: the first of the first and last words. */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  const first = Array.from(words[0])[0] ?? "";
  const last = words.length > 1 ? (Array.from(words[words.length - 1])[0] ?? "") : "";
  return (first + last).toLocaleUpperCase();
}

/** {name} placeholders filled in. */
export function fill(template: string, values: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (whole, key: string) => (key in values ? String(values[key]) : whole));
}
