import { verifyAsync } from "@noble/ed25519";

/**
 * Checks a passport token on this device, as the backend's PassportVerifier
 * does: compact JWS, EdDSA (Ed25519). The signature is checked over the bytes
 * received, never over a re-serialised payload. A key this device doesn't
 * know or no longer trusts, or a payload version it doesn't know, cannot be
 * checked: that is never "not genuine". Nor is a signed payload this page
 * can't read.
 */

/** A key from /api/v1/passport/keys: x is the raw Ed25519 key in base64url; notAfter in epoch seconds, null for the current key. */
export type PassportKey = { kid: string; x: string; notAfter: number | null };
export type PassportTrade = { trade: string; items: number; mentors: number };
/** Version 1: counts only. iat and exp in epoch seconds. */
export type PassportPayload = { v: 1; pid: string; name: string; trades: PassportTrade[]; iat: number; exp: number };
export type Verification =
  | { verdict: "genuine" | "expired"; payload: PassportPayload }
  | { verdict: "not_genuine" }
  | { verdict: "cannot_check"; reason: "key" | "version" };

const ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
const CANONICAL = /^[A-Za-z0-9_-]*$/;

/** Canonical base64url without padding, or a throw: one text for each byte string, as the backend accepts. */
export function b64urlDecode(text: string): Uint8Array {
  if (!CANONICAL.test(text) || text.length % 4 === 1) throw new Error("not base64url");
  const bytes = new Uint8Array(Math.floor((text.length * 6) / 8));
  let bits = 0;
  let value = 0;
  let at = 0;
  for (const char of text) {
    value = (value << 6) | ALPHABET.indexOf(char);
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      bytes[at++] = (value >> bits) & 0xff;
    }
  }
  // Left-over bits must be zero, or another text would mean the same bytes.
  if ((value & ((1 << bits) - 1)) !== 0) throw new Error("not canonical base64url");
  return bytes;
}

const utf8 = (bytes: Uint8Array) => new TextDecoder("utf-8", { fatal: true }).decode(bytes);
const json = (bytes: Uint8Array): unknown => JSON.parse(utf8(bytes));

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);
const isWhole = (value: unknown): value is number => Number.isSafeInteger(value);

// alg and kid, both strings, and nothing else: no crit, typ or other
// parameter this verifier would have to understand.
function kidOf(header: unknown): string | null {
  if (!isObject(header) || Object.keys(header).length !== 2) return null;
  const { alg, kid } = header;
  return alg === "EdDSA" && typeof kid === "string" ? kid : null;
}

function isPayload(payload: Record<string, unknown>): payload is PassportPayload {
  const { pid, name, trades, iat, exp } = payload;
  return (
    typeof pid === "string" &&
    typeof name === "string" &&
    Array.isArray(trades) &&
    trades.every(
      (t) => isObject(t) && typeof t.trade === "string" && isWhole(t.items) && isWhole(t.mentors),
    ) &&
    isWhole(iat) &&
    isWhole(exp)
  );
}

function publicKey(key: PassportKey): Uint8Array | null {
  try {
    const raw = b64urlDecode(key.x);
    return raw.length === 32 ? raw : null;
  } catch {
    return null;
  }
}

export async function verifyPassport(token: string, keys: PassportKey[], nowMs: number): Promise<Verification> {
  const notGenuine = { verdict: "not_genuine" } as const;
  const parts = token.split(".");
  if (parts.length !== 3) return notGenuine;
  let kid: string | null;
  let signature: Uint8Array;
  try {
    kid = kidOf(json(b64urlDecode(parts[0])));
    signature = b64urlDecode(parts[2]);
  } catch {
    return notGenuine;
  }
  if (kid === null || signature.length !== 64) return notGenuine;

  // A retired key is trusted up to and including its notAfter.
  const key = keys.find((k) => k.kid === kid && (k.notAfter === null || nowMs <= k.notAfter * 1000));
  const raw = key && publicKey(key);
  if (!raw) return { verdict: "cannot_check", reason: "key" };

  // The two parts exactly as received; base64url is ASCII.
  const input = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  // zip215: false is RFC 8032's strict rule, the same on every browser.
  if (!(await verifyAsync(signature, input, raw, { zip215: false }))) return notGenuine;

  // From here on HunarSetu signed it, so nothing was tampered with: a payload
  // this page can't read is in a format it doesn't know (or a backend bug),
  // and saying "not genuine" about it would be false.
  const unreadable = { verdict: "cannot_check", reason: "version" } as const;
  let payload: unknown;
  try {
    payload = json(b64urlDecode(parts[1]));
  } catch {
    return unreadable;
  }
  if (!isObject(payload) || payload.v !== 1 || !isPayload(payload)) return unreadable;
  const expired = Math.floor(nowMs / 1000) >= payload.exp;
  return { verdict: expired ? "expired" : "genuine", payload };
}
