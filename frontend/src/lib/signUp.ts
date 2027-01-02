import { ApiError } from "./api/errors";

/** The server's minimum (RegisterRequestDto), checked on the page first. */
export const MIN_PASSWORD = 8;

export type SignUpRefusal = "emailTaken" | "passwordShort" | "invalid" | "tooMany" | "closed" | "failed";

/** Why the server refused a sign-up. Its messages are English, for developers: they only pick ours. */
export function signUpRefusal(e: unknown): SignUpRefusal {
  if (!(e instanceof ApiError)) return "failed";
  const body = (e.body ?? {}) as { message?: unknown; fieldErrors?: Record<string, string> };
  if (e.status === 429) return "tooMany";
  // The server's switch is off (403), or this server has no sign-up at all (404).
  if (e.status === 403 || e.status === 404) return "closed";
  if (e.status === 400 || e.status === 409) {
    if (/already registered/i.test(String(body.message))) return "emailTaken";
    if (body.fieldErrors?.password) return "passwordShort";
    return "invalid";
  }
  return "failed";
}
