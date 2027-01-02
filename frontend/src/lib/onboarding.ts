import { ApiError } from "./api/errors";
import type messages from "@/i18n/messages/en.json";

export type Problem = keyof (typeof messages)["admin"]["problems"];


// ---- The worker's listing, left over when the account could not be created ----

export const PENDING_LISTING_KEY = "hunarsetu.pendingListing";

/** Only the id: what the listing says is asked of the server. */
export function readPendingListing(): number | null {
  try {
    const id = JSON.parse(sessionStorage.getItem(PENDING_LISTING_KEY) ?? "null")?.listingId;
    return typeof id === "number" ? id : null;
  } catch {
    return null;
  }
}

// Storage can be blocked or full. The screen's own state still holds the id then.
export function savePendingListing(listingId: number): void {
  try {
    sessionStorage.setItem(PENDING_LISTING_KEY, JSON.stringify({ listingId }));
  } catch (e) {
    console.warn("Could not remember the listing", e);
  }
}

export function clearPendingListing(): void {
  try {
    sessionStorage.removeItem(PENDING_LISTING_KEY);
  } catch (e) {
    console.warn("Could not forget the listing", e);
  }
}

/** null: no rate set, and the worker is listed with "Rate not set". */
export type ListingFields = { name: string; phone: string; dailyRate: number | null };

/** What the server takes for a daily rate (DailyRateRequestDto): ₹100 to ₹20,000, paise at most. */
export function isDailyRate(value: string): boolean {
  return /^\d{1,5}(\.\d{1,2})?$/.test(value) && Number(value) >= 100 && Number(value) <= 20000;
}

/**
 * What to do about the listing before creating the account. "done": it already
 * has one (the answer saying so was lost), so it must not be changed.
 */
export function listingStep(
  existing: ListingFields | null,
  hasAccount: boolean,
  wanted: ListingFields,
): "create" | "reuse" | "update" | "done" {
  if (!existing) return "create";
  if (hasAccount) return "done";
  const same =
    existing.name === wanted.name && existing.phone === wanted.phone && existing.dailyRate === wanted.dailyRate;
  return same ? "reuse" : "update";
}

// ---- Withdrawal ----

/** Space around the name is forgiven; nothing else is. NFC: keyboards differ in how they spell one letter. */
export function nameMatches(typed: string, name: string): boolean {
  const clean = (s: string) => s.trim().normalize("NFC");
  return clean(name) !== "" && clean(typed) === clean(name);
}

// ---- Errors ----

const FIELDS: Record<string, Problem> = {
  name: "name",
  phone: "phone",
  pin: "pin",
  tradeId: "tradeId",
  yearsExperience: "yearsExperience",
  dailyRate: "dailyRate",
  district: "district",
  supervisingMentorProfileId: "supervisor",
  mentorProfileId: "supervisor",
  "consent.method": "method",
  "consent.version": "consentStale",
  // The catalogue's forms
  code: "code",
  nameEn: "nameEn",
  nameHi: "nameHi",
  difficulty: "difficulty",
  nosCode: "nosCode",
};

// The server's messages are English, for developers: they only pick ours.
const MESSAGES: [RegExp, Problem][] = [
  [/^Phone already registered$/, "phoneTaken"],
  [/^Name has a character that cannot be shown/, "nameCharacters"],
  [/^Phone already registered:/, "listingPhoneTaken"],
  [/^Consent version/, "consentStale"],
  [/^Trade not found/, "tradeId"],
  [/^Mentor profile not found/, "supervisor"],
  [/^(Trade|Task) code already exists$/, "codeTaken"],
  [/^Trade name already exists$/, "tradeExists"],
  [/^rubricJson/, "rubricInvalid"],
];

/** The message keys (admin.problems.*) for a failed request. */
export function problemsFrom(e: unknown): Problem[] {
  if (!(e instanceof ApiError)) return ["network"];
  const body = (e.body ?? {}) as { message?: unknown; fieldErrors?: Record<string, string> };
  if (e.status === 400 && body.fieldErrors) {
    return [...new Set(Object.keys(body.fieldErrors).map((field) => FIELDS[field] ?? "invalid"))];
  }
  if (e.status === 400 || e.status === 409) {
    const known = MESSAGES.find(([pattern]) => pattern.test(String(body.message)));
    if (known) return [known[1]];
    return [e.status === 400 ? "invalid" : "conflict"];
  }
  if (e.status === 403) return ["forbidden"];
  if (e.status === 404) return ["notFound"];
  return ["network"];
}
