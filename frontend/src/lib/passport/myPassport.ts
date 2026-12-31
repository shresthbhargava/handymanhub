import type { ApiClient } from "../api/client";
import { ApiError, classify } from "../api/errors";

/** What POST /api/v1/me/passport answers, and what this phone keeps of the last one. */
export type IssuedPassport = { token: string; pid: string; expiresAt: string };

/** Kept with the user's other saved answers (saved:<userId>:passport), so logging out forgets it. */
export const KEPT_PASSPORT = "passport";

export type NameForm = "FULL" | "FIRST";

/**
 * Why a passport could not be issued or made not current. no_trades: no
 * counted work, or only safety-capped trades. consent_not_covered: the
 * worker's consent version does not cover a passport. no_keys: the server has no
 * signing keys. not_available: passports are off on this server. name: the
 * server cannot put the account's name on a passport (400); only the pilot
 * team can correct it.
 */
export type PassportFailure =
  | "no_trades"
  | "no_consent"
  | "consent_not_covered"
  | "no_keys"
  | "not_available"
  | "name"
  | "network"
  | "failed";

type Api = Pick<ApiClient, "request">;

const TIMEOUT_MS = 30_000;
const STATUS_TIMEOUT_MS = 10_000;

export function failureOf(e: unknown): PassportFailure {
  if (e instanceof ApiError) {
    if (e.status === 409) {
      const message = (e.body as { message?: unknown } | null)?.message;
      return message === "consentDoesNotCoverPassports" ? "consent_not_covered" : "no_trades";
    }
    if (e.status === 403) return "no_consent";
    if (e.status === 503) return "no_keys";
    if (e.status === 404) return "not_available";
    if (e.status === 400) return "name";
    return "failed";
  }
  return classify(e) === "network" ? "network" : "failed";
}

/** The backend's PassportName.MAX_LENGTH, in code points. */
export const PASSPORT_NAME_MAX = 30;

/**
 * The name as the backend's PassportName would put it on a passport: NFC,
 * spaces trimmed, words joined by one space; the first word alone for FIRST.
 * fullFits: the full name is within the server's 30 code points.
 */
export function passportNames(accountName: string): { full: string; first: string; fullFits: boolean } {
  const words = accountName
    .normalize("NFC")
    .replace(/^\p{Zs}+|\p{Zs}+$/gu, "")
    .split(/\p{Zs}+/u);
  const full = words.join(" ");
  return { full, first: words[0], fullFits: [...full].length <= PASSPORT_NAME_MAX };
}

const isIssued = (value: unknown): value is IssuedPassport => {
  const { token, pid, expiresAt } = (value ?? {}) as Record<string, unknown>;
  return typeof token === "string" && typeof pid === "string" && typeof expiresAt === "string";
};

/** A new passport for this user; the server makes every earlier one not current. */
export async function issuePassport(api: Api, userId: number, name: NameForm): Promise<IssuedPassport> {
  const answer = await api.request<unknown>("POST", "/api/v1/me/passport", { name }, {
    asUser: userId,
    timeoutMs: TIMEOUT_MS,
  });
  if (!isIssued(answer)) throw new Error("The server's answer is not a passport");
  const { token, pid, expiresAt } = answer;
  return { token, pid, expiresAt };
}

/** Every passport of this user stops being current. */
export async function revokePassports(api: Api, userId: number): Promise<void> {
  await api.request<void>("POST", "/api/v1/me/passport/revoke", undefined, { asUser: userId, timeoutMs: TIMEOUT_MS });
}

/** Whether a passport is still current, as anyone checking it would be told; null without a clear answer. */
export async function passportStatus(api: Api, pid: string): Promise<"current" | "not_current" | null> {
  try {
    const answer = await api.request<{ status?: unknown } | null>("POST", "/api/v1/passport/status", { pid }, {
      auth: false,
      timeoutMs: STATUS_TIMEOUT_MS,
    });
    const status = answer?.status;
    return status === "current" || status === "not_current" ? status : null;
  } catch {
    return null;
  }
}
