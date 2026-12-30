import { afterEach, describe, expect, it, vi } from "vitest";
import { checkPassport, KEYS_STORAGE_KEY, parseKeys, TEST_KEY_KID, type CheckDeps } from "./check";
import { golden, goldenKey, signed, withPayload } from "./testTokens";

const API = "https://api.example.test";
const NOW = 1_800_000_000_000;
const KEYS = { keys: [{ kid: golden.kid, kty: "OKP", crv: "Ed25519", x: golden.publicKeyRaw, notAfter: null }] };

type Call = { url: string; init?: RequestInit };
type Answer = (call: Call) => Response | Promise<Response>;

const ok = (body: unknown) => () => Response.json(body);
const offline: Answer = () => {
  throw new TypeError("Failed to fetch");
};

/** A fake network: one answer per path, and every call it was asked. */
function setup({
  keys = ok(KEYS),
  status = ok({ status: "current" }),
  stored,
  now = NOW,
  canVerify = () => true,
}: { keys?: Answer; status?: Answer; stored?: string; now?: number; canVerify?: () => boolean } = {}) {
  const calls: Call[] = [];
  const store = new Map<string, string>(stored === undefined ? [] : [[KEYS_STORAGE_KEY, stored]]);
  const deps: CheckDeps = {
    apiBase: API,
    fetch: (async (url: string, init?: RequestInit) => {
      const call = { url, init };
      calls.push(call);
      if (url === `${API}/api/v1/passport/keys`) return keys(call);
      if (url === `${API}/api/v1/passport/status`) return status(call);
      throw new Error(`unexpected ${url}`);
    }) as typeof fetch,
    storage: { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => void store.set(k, v) },
    now: () => now,
    canVerify,
  };
  return { deps, calls, store };
}

const statusCalls = (calls: Call[]) => calls.filter((c) => c.url.endsWith("/status"));

describe("checkPassport", () => {
  it("genuineAndCurrent", async () => {
    const { deps, calls } = setup();

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "current", payload: golden.payload });
    // Only the pid goes to the server, without credentials of any kind.
    const [status] = statusCalls(calls);
    expect(status.init?.method).toBe("POST");
    expect(status.init?.body).toBe(JSON.stringify({ pid: golden.payload.pid }));
    // Asked afresh every time: a cached "current" could hide a revocation.
    expect(status.init?.cache).toBe("no-store");
    for (const call of calls) {
      expect(call.url + String(call.init?.body ?? "")).not.toContain(golden.token.split(".")[2]);
      expect(new Headers(call.init?.headers).has("Authorization")).toBe(false);
      expect(call.init?.credentials).toBe("omit");
    }
  });

  it("genuineButNoLongerCurrent", async () => {
    const { deps } = setup({ status: ok({ status: "not_current" }) });

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "not_current", payload: golden.payload });
  });

  it("genuineButExpiredByTheDeviceClockWithoutAskingTheStatus", async () => {
    const { deps, calls } = setup({ now: (golden.payload.exp as number) * 1000 });

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "expired", payload: golden.payload });
    expect(statusCalls(calls)).toEqual([]);
  });

  it("genuineWithStatusUnknownOfflineFromKeysKeptByAnEarlierVisit", async () => {
    const first = setup();
    await checkPassport(golden.token, first.deps);
    const stored = first.store.get(KEYS_STORAGE_KEY);
    expect(stored).toBeDefined();

    const { deps } = setup({ keys: offline, status: offline, stored });
    expect(await checkPassport(golden.token, deps)).toEqual({ state: "status_unknown", payload: golden.payload });
  });

  it("statusThatIsNotAClearAnswerIsUnknown", async () => {
    for (const status of [() => new Response("", { status: 404 }), ok({ status: "maybe" }), () => new Response("x")]) {
      const { deps } = setup({ status });
      expect((await checkPassport(golden.token, deps)).state).toBe("status_unknown");
    }
  });

  it("keyUnknownOfflineWithNothingKept", async () => {
    const { deps } = setup({ keys: offline });

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "key_unknown" });
  });

  it("unknownKidRefetchesTheKeysOnceBypassingTheCacheThenCannotCheck", async () => {
    const token = await signed(JSON.stringify({ alg: "EdDSA", kid: "newkid01" }), JSON.stringify(golden.payload));
    const { deps, calls } = setup();

    expect(await checkPassport(token, deps)).toEqual({ state: "key_unknown" });
    const keyCalls = calls.filter((c) => c.url.endsWith("/keys"));
    expect(keyCalls.map((c) => c.init?.cache)).toEqual(["default", "reload"]);
    expect(statusCalls(calls)).toEqual([]);
  });

  it("aKeyFoundByTheRefetchIsUsedAndKept", async () => {
    let answered = 0;
    const { deps, store } = setup({ keys: () => Response.json(answered++ === 0 ? { keys: [] } : KEYS) });

    expect((await checkPassport(golden.token, deps)).state).toBe("current");
    expect(parseKeys(JSON.parse(store.get(KEYS_STORAGE_KEY)!))).toEqual([goldenKey]);
  });

  it("keysThatAre404TwiceWithNoKeptKeyAreNotIssuedHereNeverNotGenuine", async () => {
    const missing = () => new Response("", { status: 404 });
    const { deps, calls } = setup({ keys: missing });

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "not_issued_here" });
    expect(calls.filter((c) => c.url.endsWith("/keys")).map((c) => c.init?.cache)).toEqual(["default", "reload"]);

    // A kept key of another kid doesn't help either.
    const other = JSON.stringify({ keys: [{ ...KEYS.keys[0], kid: "other" }] });
    expect(await checkPassport(golden.token, setup({ keys: missing, stored: other }).deps)).toEqual({
      state: "not_issued_here",
    });
  });

  it("a404AndThenNoAnswerIsOnlyKeyUnknown", async () => {
    let answered = 0;
    const keys: Answer = (call) => (answered++ === 0 ? new Response("", { status: 404 }) : offline(call));
    expect(await checkPassport(golden.token, setup({ keys }).deps)).toEqual({ state: "key_unknown" });

    answered = 0;
    const flipped: Answer = (call) => (answered++ === 0 ? offline(call) : new Response("", { status: 404 }));
    expect(await checkPassport(golden.token, setup({ keys: flipped }).deps)).toEqual({ state: "key_unknown" });
  });

  it("anUnknownVersionStaysKeyUnknownEvenWhereKeysAre404", async () => {
    const stored = JSON.stringify(KEYS);
    const { deps } = setup({ keys: () => new Response("", { status: 404 }), stored });

    expect(await checkPassport(await withPayload({ v: 2 }), deps)).toEqual({ state: "key_unknown" });
  });

  it("anUnknownPayloadVersionIsKeyUnknownNotNotGenuine", async () => {
    const { deps } = setup();

    expect(await checkPassport(await withPayload({ v: 2 }), deps)).toEqual({ state: "key_unknown" });
  });

  it("keysTheServerWontGiveFallBackToTheKeptOnes", async () => {
    const stored = JSON.stringify(KEYS);
    for (const keys of [() => new Response("", { status: 404 }), ok({ nope: 1 }), () => new Response("{")]) {
      const { deps } = setup({ keys, stored });
      expect((await checkPassport(golden.token, deps)).state).toBe("current");
    }
  });

  it("thisBrowserCannotCheckWithoutSecureContextOrCrypto", async () => {
    const { deps, calls } = setup({ canVerify: () => false });

    expect(await checkPassport(golden.token, deps)).toEqual({ state: "browser" });
    expect(calls).toEqual([]);
  });

  it("notGenuine", async () => {
    const [header, payload, signature] = golden.token.split(".");
    const flipped = signature.replace(/^./, (c) => (c === "A" ? "B" : "A"));
    const { deps, calls } = setup();

    expect(await checkPassport(`${header}.${payload}.${flipped}`, deps)).toEqual({ state: "not_genuine" });
    expect(await checkPassport("not a passport", deps)).toEqual({ state: "not_genuine" });
    expect(statusCalls(calls)).toEqual([]);
  });
});

describe("parseKeys", () => {
  it("readsEd25519JwksAndSkipsAnythingElse", () => {
    const retired = { kid: "old", kty: "OKP", crv: "Ed25519", x: "abc", notAfter: 1_700_000_000 };
    const body = {
      keys: [KEYS.keys[0], retired, { ...retired, kid: "rsa", kty: "RSA" }, { ...retired, notAfter: "soon" }, null],
    };

    expect(parseKeys(body)).toEqual([goldenKey, { kid: "old", x: "abc", notAfter: 1_700_000_000 }]);
    expect(parseKeys({})).toBeNull();
    expect(parseKeys(null)).toBeNull();
  });
});

// The RFC 8032 TEST 1 key's private key is public: a production build never
// trusts it, from the server, this device or the build, unless the e2e build
// asks for it (NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY=true).
describe("theRfcTestKey", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it("isTheGoldenKey", () => {
    expect(TEST_KEY_KID).toBe("If4x36FU");
    expect(golden.kid).toBe(TEST_KEY_KID);
  });

  it("isDroppedInAProductionBuild", () => {
    vi.stubEnv("NODE_ENV", "production");
    vi.stubEnv("NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY", "");
    const other = { kid: "other", kty: "OKP", crv: "Ed25519", x: "abc", notAfter: null };

    expect(parseKeys({ keys: [KEYS.keys[0], other] })).toEqual([{ kid: "other", x: "abc", notAfter: null }]);
    // By its key too, whatever kid it is given.
    expect(parseKeys({ keys: [{ ...KEYS.keys[0], kid: "renamed" }] })).toEqual([]);
  });

  it("isKeptInAProductionBuildThatAllowsIt", () => {
    vi.stubEnv("NODE_ENV", "production");
    vi.stubEnv("NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY", "true");

    expect(parseKeys(KEYS)).toEqual([goldenKey]);
  });

  it("isKeptOutsideAProductionBuild", () => {
    vi.stubEnv("NODE_ENV", "development");

    expect(parseKeys(KEYS)).toEqual([goldenKey]);
  });

  it("cannotCheckThePassportItSignsInAProductionBuild", async () => {
    vi.stubEnv("NODE_ENV", "production");
    const { deps } = setup({ stored: JSON.stringify(KEYS) });

    expect(await checkPassport(golden.token, { ...deps, bundled: [goldenKey] })).toEqual({ state: "key_unknown" });
  });
});
