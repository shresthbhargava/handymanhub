import { verifyPassport, type PassportKey, type PassportPayload, type Verification } from "./verify";

/** Where this device keeps the keys it last fetched, so it can check offline later. */
export const KEYS_STORAGE_KEY = "hunarsetu.passportKeys";

/**
 * What /verify/ says. The first four are genuine passports. key_unknown: this
 * device can't check it yet (a key or format it doesn't know); never "not
 * genuine". not_issued_here: the server answers 404 for keys (passports are
 * off there) and no key kept here matched. browser: this browser has no
 * secure context or crypto to check with.
 */
export type CheckOutcome =
  | { state: "current" | "not_current" | "expired" | "status_unknown"; payload: PassportPayload }
  | { state: "key_unknown" | "not_issued_here" | "browser" | "not_genuine" };

export type CheckDeps = {
  apiBase: string;
  /** Plain fetch: these calls are public, and must never send a login. */
  fetch: typeof fetch;
  storage: Pick<Storage, "getItem" | "setItem"> | null;
  now: () => number;
  canVerify: () => boolean;
  /** Keys built into the page, for a device that has never fetched any. */
  bundled?: PassportKey[];
};

const TIMEOUT_MS = 10_000;

/**
 * The RFC 8032 section 7.1 TEST 1 key: the tests' and the e2e stack's. Its
 * private key is published, so anyone could sign a passport with it.
 */
export const TEST_KEY_KID = "If4x36FU";
const TEST_KEY_X = "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo";

// Read where it is used: Next inlines both at build time. Only the e2e build
// sets NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY.
const testKeyRefused = () =>
  process.env.NODE_ENV === "production" && process.env.NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY !== "true";

/** Without the TEST 1 key (by kid or by key) in a production build. */
function withoutTestKey(keys: PassportKey[]): PassportKey[] {
  return testKeyRefused() ? keys.filter((key) => key.kid !== TEST_KEY_KID && key.x !== TEST_KEY_X) : keys;
}

/** The keys in a /api/v1/passport/keys answer (JWKs), or null if it is not one. */
export function parseKeys(body: unknown): PassportKey[] | null {
  const keys = (body as { keys?: unknown } | null)?.keys;
  if (!Array.isArray(keys)) return null;
  return withoutTestKey(
    keys.flatMap((key): PassportKey[] => {
      const { kid, kty, crv, x, notAfter } = (key ?? {}) as Record<string, unknown>;
      if (kty !== "OKP" || crv !== "Ed25519" || typeof kid !== "string" || typeof x !== "string") return [];
      if (notAfter !== null && notAfter !== undefined && !Number.isSafeInteger(notAfter)) return [];
      return [{ kid, x, notAfter: (notAfter as number | null | undefined) ?? null }];
    }),
  );
}

function storedKeys(deps: CheckDeps): PassportKey[] | null {
  try {
    const stored = deps.storage?.getItem(KEYS_STORAGE_KEY);
    return stored ? parseKeys(JSON.parse(stored)) : null;
  } catch {
    return null;
  }
}

const request = (deps: CheckDeps, path: string, init: RequestInit) =>
  deps.fetch(`${deps.apiBase}${path}`, { ...init, credentials: "omit", signal: AbortSignal.timeout(TIMEOUT_MS) });

/** The server's keys, kept on this device; "missing" for a 404; null without a usable answer. */
async function fetchKeys(deps: CheckDeps, cache: RequestCache): Promise<PassportKey[] | "missing" | null> {
  try {
    const response = await request(deps, "/api/v1/passport/keys", { cache });
    if (response.status === 404) return "missing";
    if (!response.ok) return null;
    const keys = parseKeys(await response.json());
    if (keys) {
      try {
        // Kept as the server sent them, minus what this page can't use.
        const jwks = keys.map((key) => ({ ...key, kty: "OKP", crv: "Ed25519" }));
        deps.storage?.setItem(KEYS_STORAGE_KEY, JSON.stringify({ keys: jwks }));
      } catch {
        // Storage full or blocked: this check still works.
      }
    }
    return keys;
  } catch {
    return null;
  }
}

async function status(deps: CheckDeps, pid: string): Promise<"current" | "not_current" | "status_unknown"> {
  try {
    const response = await request(deps, "/api/v1/passport/status", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      // The pid only: the passport itself never leaves this device.
      body: JSON.stringify({ pid }),
      cache: "no-store",
    });
    if (!response.ok) return "status_unknown";
    const answer = ((await response.json()) as { status?: unknown } | null)?.status;
    return answer === "current" || answer === "not_current" ? answer : "status_unknown";
  } catch {
    return "status_unknown";
  }
}

export async function checkPassport(token: string, deps: CheckDeps): Promise<CheckOutcome> {
  if (!deps.canVerify()) return { state: "browser" };
  try {
    // Fresh keys when online (the HTTP cache may answer); else those kept here.
    const fetched = await fetchKeys(deps, "default");
    const bundled = deps.bundled && withoutTestKey(deps.bundled);
    const keys = (Array.isArray(fetched) ? fetched : null) ?? storedKeys(deps) ?? bundled ?? [];
    let result: Verification = await verifyPassport(token, keys, deps.now());
    let missing = false;
    if (result.verdict === "cannot_check" && result.reason === "key") {
      // Perhaps a key newer than the cached answer: ask the server itself, once.
      const fresh = await fetchKeys(deps, "reload");
      if (Array.isArray(fresh)) result = await verifyPassport(token, fresh, deps.now());
      // This server has no passports at all, and nothing kept here matched.
      missing = fetched === "missing" && fresh === "missing";
    }
    switch (result.verdict) {
      case "not_genuine":
        return { state: "not_genuine" };
      case "cannot_check":
        return { state: missing && result.reason === "key" ? "not_issued_here" : "key_unknown" };
      case "expired":
        return { state: "expired", payload: result.payload };
      case "genuine":
        return { state: await status(deps, result.payload.pid), payload: result.payload };
    }
  } catch {
    // The crypto failed to run: this browser can't check, which says nothing about the passport.
    return { state: "browser" };
  }
}

/** Whether this browser can check a signature: WebCrypto needs a secure context. */
export function browserCanVerify(): boolean {
  return (
    typeof window !== "undefined" &&
    window.isSecureContext === true &&
    typeof globalThis.crypto?.subtle?.digest === "function" &&
    typeof TextDecoder === "function"
  );
}
