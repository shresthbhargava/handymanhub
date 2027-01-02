// @vitest-environment jsdom
import "fake-indexeddb/auto";
import { deleteDB } from "idb";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openDb } from "../db";
import { getAccessToken, SessionStore, setAccessToken, type Session } from "../session/session";
import { ApiClient } from "./client";
import { ApiError, classify } from "./errors";

const BASE = "http://api.test";
const REFRESH = "/api/v1/auth/refresh";
const LOGOUT = "/api/v1/auth/logout";

const asha: Session = { userId: 7, role: "WORKER", name: "Asha", refreshToken: "r1" };

type Call = { path: string; method: string; headers: Headers; body: unknown };
type Handler = (call: Call) => Response | Promise<Response>;

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status });
}

function authResponse(n: number, userId = 7) {
  return {
    token: `a${n}`,
    refreshToken: `r${n}`,
    userId,
    customerId: null,
    name: "Asha",
    email: null,
    role: "WORKER",
  };
}

function setup(handler: Handler) {
  const calls: Call[] = [];
  const fetchImpl = (async (url: string, init: RequestInit) => {
    const call: Call = {
      path: url.slice(BASE.length),
      method: init.method!,
      headers: new Headers(init.headers),
      body: init.body ? JSON.parse(init.body as string) : undefined,
    };
    calls.push(call);
    return handler(call);
  }) as typeof fetch;
  const session = new SessionStore();
  const client = new ApiClient(BASE, session, fetchImpl);
  const lost = vi.fn();
  client.onSessionLost(lost);
  const count = (path: string) => calls.filter((c) => c.path === path).length;
  return { client, session, calls, lost, count };
}

/** Accepts only the access token a2, which the refresh call hands out. */
const expiredToken: Handler = (call) => {
  if (call.path === REFRESH) return json(200, authResponse(2));
  return call.headers.get("Authorization") === "Bearer a2"
    ? json(200, { path: call.path })
    : json(401, { message: "expired" });
};

/** The error a request fails with. */
function failure(request: Promise<unknown>): Promise<ApiError> {
  return request.then(
    () => Promise.reject(new Error("expected the request to fail")),
    (e: ApiError) => e,
  );
}

/** Long enough for IndexedDB and the stubbed network to finish whatever can finish. */
const settle = () => new Promise<void>((resolve) => setTimeout(resolve, 20));

const hang = () => new Promise<Response>(() => {});

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => (resolve = r));
  return { promise, resolve };
}

beforeEach(async () => {
  await deleteDB("hunarsetu");
  setAccessToken(null);
  localStorage.clear();
});

describe("request", () => {
  it("attachesTheAccessToken", async () => {
    const { client, calls } = setup(() => json(200, { ok: true }));
    setAccessToken("a1");

    expect(await client.request("GET", "/api/v1/me/profile")).toEqual({ ok: true });

    expect(calls).toHaveLength(1);
    expect(calls[0].headers.get("Authorization")).toBe("Bearer a1");
    expect(calls[0].headers.has("Content-Type")).toBe(false);
  });

  it("sendsJsonAndAllowsExtraHeaders", async () => {
    const { client, calls } = setup(() => new Response(null, { status: 204 }));
    setAccessToken("a1");

    const result = await client.request("POST", "/x", { n: 1 }, { headers: { Idempotency: "k" } });

    expect(result).toBeUndefined();
    expect(calls[0].body).toEqual({ n: 1 });
    expect(calls[0].headers.get("Content-Type")).toBe("application/json");
    expect(calls[0].headers.get("Idempotency")).toBe("k");
  });

  it("returnsUndefinedForAnEmptyBody", async () => {
    const { client } = setup(() => new Response("", { status: 200 }));
    setAccessToken("a1");

    expect(await client.request("POST", "/x")).toBeUndefined();
  });

  it("throwsApiErrorWithTheParsedBody", async () => {
    const { client } = setup(() => json(409, { message: "taken" }));
    setAccessToken("a1");

    const error = await failure(client.request("POST", "/x", {}));

    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(409);
    expect(error.body).toEqual({ message: "taken" });
  });

  it("keepsANonJsonErrorBodyAsText", async () => {
    const { client } = setup(() => new Response("<html>Bad gateway</html>", { status: 502 }));
    setAccessToken("a1");

    const error = await failure(client.request("GET", "/x"));

    expect(error.status).toBe(502);
    expect(error.body).toBe("<html>Bad gateway</html>");
  });

  it("authFalseSendsNoTokenAndNeverRefreshes", async () => {
    const { client, session, calls, lost } = setup(() => json(401, {}));
    await session.save(asha);
    setAccessToken("a1");

    await expect(client.pinLogin("9000000000", "0000")).rejects.toMatchObject({ status: 401 });

    expect(calls.map((c) => c.path)).toEqual(["/api/v1/auth/pin-login"]);
    expect(calls[0].headers.has("Authorization")).toBe(false);
    expect(await session.load()).toEqual(asha);
    expect(lost).not.toHaveBeenCalled();
  });

  it("doesNotCallFetchAsAMethodOfTheClient", async () => {
    // Browsers throw "Illegal invocation" when window.fetch gets another `this`.
    const fetchImpl = function (this: unknown) {
      if (this !== undefined) throw new TypeError("Illegal invocation");
      return Promise.resolve(json(200, { ok: true }));
    } as typeof fetch;
    const client = new ApiClient(BASE, new SessionStore(), fetchImpl);

    expect(await client.request("GET", "/x", undefined, { auth: false })).toEqual({ ok: true });
  });
});

describe("download", () => {
  it("returnsTheBodyAsABlobSentWithTheToken", async () => {
    const { client, calls } = setup(
      () => new Response("a,b\r\n1,2\r\n", { status: 200, headers: { "Content-Type": "text/csv" } }),
    );
    setAccessToken("a1");

    const blob = await client.download("/api/v1/pilot/export/ratings.csv");

    expect(await blob.text()).toBe("a,b\r\n1,2\r\n");
    expect(calls).toHaveLength(1);
    expect(calls[0].method).toBe("GET");
    expect(calls[0].headers.get("Authorization")).toBe("Bearer a1");
  });

  it("refreshesLikeAnyRequest", async () => {
    const { client, session, calls } = setup((call) =>
      call.path === REFRESH
        ? json(200, authResponse(2))
        : call.headers.get("Authorization") === "Bearer a2"
          ? new Response("x", { status: 200 })
          : json(401, { message: "expired" }),
    );
    await session.save(asha);
    setAccessToken("a1", 7);

    expect(await (await client.download("/f.csv", { asUser: 7 })).text()).toBe("x");
    expect(calls.map((c) => c.path)).toEqual(["/f.csv", REFRESH, "/f.csv"]);
  });

  it("throwsApiErrorWithTheParsedBody", async () => {
    const { client } = setup(() => json(503, { message: "PILOT_EXPORT_KEY is not configured" }));
    setAccessToken("a1");
    const e = await failure(client.download("/f.csv"));
    expect(e).toBeInstanceOf(ApiError);
    expect(e.status).toBe(503);
    expect(e.body).toEqual({ message: "PILOT_EXPORT_KEY is not configured" });
  });
});

describe("refresh", () => {
  it("refreshesOnceThenRetries", async () => {
    const { client, session, calls } = setup(expiredToken);
    await session.save(asha);
    setAccessToken("a1");

    expect(await client.request("POST", "/x", { n: 1 })).toEqual({ path: "/x" });

    expect(calls.map((c) => c.path)).toEqual(["/x", REFRESH, "/x"]);
    expect(calls[1].body).toEqual({ refreshToken: "r1" });
    expect(calls[1].headers.has("Authorization")).toBe(false);
    expect(calls[2].body).toEqual({ n: 1 });
    expect((await session.load())?.refreshToken).toBe("r2");
    expect(getAccessToken()).toBe("a2");
  });

  it("retriesOnlyOnce", async () => {
    const { client, session, calls } = setup((call) =>
      call.path === REFRESH ? json(200, authResponse(2)) : json(401, {}),
    );
    await session.save(asha);
    setAccessToken("a1");

    await expect(client.request("GET", "/x")).rejects.toMatchObject({ status: 401 });

    expect(calls.map((c) => c.path)).toEqual(["/x", REFRESH, "/x"]);
  });

  it("concurrent401sShareOneRefresh", async () => {
    const { client, session, count } = setup(expiredToken);
    await session.save(asha);
    setAccessToken("a1");

    const results = await Promise.all(["/a", "/b", "/c"].map((p) => client.request("GET", p)));

    expect(results).toEqual([{ path: "/a" }, { path: "/b" }, { path: "/c" }]);
    expect(count(REFRESH)).toBe(1);
  });

  it("aLate401ForTheOldTokenDoesNotRefreshAgain", async () => {
    const slow = deferred<Response>();
    const { client, session, count } = setup((call) =>
      call.path === "/slow" && call.headers.get("Authorization") === "Bearer a1"
        ? slow.promise
        : expiredToken(call),
    );
    await session.save(asha);
    setAccessToken("a1");

    const late = client.request("GET", "/slow");
    await client.request("GET", "/fast");
    slow.resolve(json(401, {}));

    expect(await late).toEqual({ path: "/slow" });
    expect(count(REFRESH)).toBe(1);
  });

  it("noAccessTokenRefreshesFromStoredSession", async () => {
    const { client, session, calls } = setup(expiredToken);
    await session.save(asha);

    expect(await client.request("GET", "/x")).toEqual({ path: "/x" });

    expect(calls.map((c) => c.path)).toEqual([REFRESH, "/x"]);
  });

  it("withNoSessionAtAllItFailsWithoutCallingTheServer", async () => {
    const { client, calls, lost } = setup(expiredToken);

    await expect(client.request("GET", "/x")).rejects.toMatchObject({ status: 401 });

    expect(calls).toHaveLength(0);
    expect(lost).not.toHaveBeenCalled();
  });

  it.each([400, 401, 403])("refreshFailureClearsTheSessionAndNotifies (%i)", async (status) => {
    const { client, session, lost, count } = setup((call) =>
      call.path === REFRESH ? json(status, {}) : json(401, {}),
    );
    await session.save(asha);
    setAccessToken("a1");

    const results = await Promise.allSettled(["/a", "/b", "/c"].map((p) => client.request("GET", p)));

    for (const result of results) {
      expect(result).toMatchObject({ status: "rejected", reason: { status: 401 } });
    }
    expect(count(REFRESH)).toBe(1);
    expect(lost).toHaveBeenCalledTimes(1);
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
  });

  it("notifiesWhenTheStoredSessionHasGoneAway", async () => {
    const { client, lost } = setup(() => json(401, {}));
    setAccessToken("a1");

    await expect(client.request("GET", "/a")).rejects.toMatchObject({ status: 401 });
    await expect(client.request("GET", "/b")).rejects.toMatchObject({ status: 401 });

    expect(lost).toHaveBeenCalledTimes(1);
    expect(getAccessToken()).toBeNull();
  });

  it("refreshNetworkFailureKeepsTheSession", async () => {
    let online = false;
    const { client, session, lost } = setup((call) => {
      if (call.path === REFRESH && !online) return Promise.reject(new TypeError("Failed to fetch"));
      return expiredToken(call);
    });
    await session.save(asha);

    const error = await failure(client.request("GET", "/x"));

    expect(classify(error)).toBe("network");
    expect(await session.load()).toEqual(asha);
    expect(lost).not.toHaveBeenCalled();

    // The failed refresh is not cached: the next request tries again.
    online = true;
    expect(await client.request("GET", "/x")).toEqual({ path: "/x" });
  });

  it.each([408, 429, 500, 503])("aTransientRefreshStatusKeepsTheSession (%i)", async (status) => {
    const { client, session, lost } = setup((call) =>
      call.path === REFRESH ? json(status, {}) : json(401, {}),
    );
    await session.save(asha);
    setAccessToken("a1");

    const error = await failure(client.request("GET", "/x"));

    expect(error.status).toBe(status);
    expect(classify(error)).toBe("transient");
    expect(await session.load()).toEqual(asha);
    expect(lost).not.toHaveBeenCalled();
  });

  it("onSessionLostSupportsMultipleListenersAndUnsubscribe", async () => {
    const { client, session, lost } = setup((call) => json(call.path === REFRESH ? 400 : 401, {}));
    const second = vi.fn();
    const removed = vi.fn();
    client.onSessionLost(second);
    const unsubscribe = client.onSessionLost(removed);
    unsubscribe();
    await session.save(asha);

    await failure(client.request("GET", "/x"));

    expect(lost).toHaveBeenCalledTimes(1);
    expect(second).toHaveBeenCalledTimes(1);
    expect(removed).not.toHaveBeenCalled();
  });

  it("aNewUsersRequestDoesNotWaitForThePreviousUsersRefresh", async () => {
    const started = deferred<void>();
    const { client, session, calls } = setup((call) => {
      if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(9, 8));
      if (call.path !== REFRESH) {
        return call.headers.get("Authorization") === "Bearer a10"
          ? json(200, { ok: true })
          : json(401, {});
      }
      if ((call.body as { refreshToken: string }).refreshToken === "r9") {
        return json(200, authResponse(10, 8));
      }
      started.resolve();
      return hang();
    });
    await session.save(asha);
    void client.request("GET", "/x").catch(() => {});
    await started.promise;
    await client.pinLogin("9000000001", "1234");

    expect(await client.request("GET", "/y")).toEqual({ ok: true });
    expect(calls.filter((c) => c.path === REFRESH)).toHaveLength(2);
  });

  it("requestFromPreviousUserIsNotReplayedAfterUserSwitch", async () => {
    const reply = deferred<Response>();
    const started = deferred<void>();
    const { client, session, count, lost } = setup((call) => {
      if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(9, 8));
      started.resolve();
      return reply.promise;
    });
    await session.save(asha);
    setAccessToken("a1");

    const fromAsha = failure(client.request("POST", "/x", { n: 1 }));
    await started.promise;
    await client.pinLogin("9000000001", "1234");
    reply.resolve(json(401, {}));

    expect(await fromAsha).toMatchObject({ name: "ApiError", status: 401 });
    expect(count("/x")).toBe(1);
    expect(count(REFRESH)).toBe(0);
    expect(await session.load()).toMatchObject({ userId: 8 });
    expect(getAccessToken()).toBe("a9");
    expect(lost).not.toHaveBeenCalled();
  });

  it.each([200, 401])(
    "aRefreshThatOutlivesANewLoginLeavesTheNewSessionAlone (%i)",
    async (status) => {
      const reply = deferred<Response>();
      const started = deferred<void>();
      const { client, session, lost } = setup((call) => {
        if (call.path === REFRESH) {
          started.resolve();
          return reply.promise;
        }
        if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(9, 8));
        return json(401, {});
      });
      await session.save(asha);

      const stale = client.request("GET", "/x").catch((e) => e);
      await started.promise;
      await client.pinLogin("9000000001", "1234");
      reply.resolve(json(status, authResponse(2)));

      expect(await stale).toMatchObject({ status: 401 });
      expect(await session.load()).toMatchObject({ userId: 8, refreshToken: "r9" });
      expect(getAccessToken()).toBe("a9");
      expect(lost).not.toHaveBeenCalled();
    },
  );
});

describe("asUser", () => {
  const bela: Session = { userId: 8, role: "WORKER", name: "Bela", refreshToken: "r9" };
  /** Logs Asha (7) in with a1; refreshing Bela's r9 gives a10. */
  const twoUsers: Handler = (call) => {
    if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(1));
    if (call.path === REFRESH) return json(200, authResponse(10, 8));
    return json(200, { ok: true });
  };
  const sent = (calls: Call[]) => calls.slice(1).map((c) => [c.path, c.headers.get("Authorization")]);

  it("asUserMismatchNeverSendsWithTheOtherUsersToken", async () => {
    const { client, calls, lost } = setup(twoUsers);
    await client.pinLogin("9000000000", "1234");

    const error = await failure(client.request("PUT", "/x", {}, { asUser: 8 }));

    expect(error.status).toBe(401);
    expect(classify(error)).toBe("auth");
    expect(sent(calls)).toEqual([]);
    expect(lost).not.toHaveBeenCalled();
    expect(getAccessToken()).toBe("a1");
  });

  it("asUserRefreshesFromThatUsersStoredSessionInsteadOfTheHeldToken", async () => {
    const { client, session, calls } = setup(twoUsers);
    await client.pinLogin("9000000000", "1234");
    await session.save(bela); // another tab

    await client.request("PUT", "/x", {}, { asUser: 8 });
    await client.request("PUT", "/y", {}, { asUser: 8 });

    expect(sent(calls)).toEqual([
      [REFRESH, null],
      ["/x", "Bearer a10"],
      ["/y", "Bearer a10"],
    ]);
  });

  it("asUserSendsTheHeldTokenWhenItIsThatUsers", async () => {
    const { client, session, calls } = setup(twoUsers);
    await client.pinLogin("9000000000", "1234");
    await session.save(bela);

    await client.request("PUT", "/x", {}, { asUser: 7 });

    expect(sent(calls)).toEqual([["/x", "Bearer a1"]]);
  });

  it("asUserIsNotReplayedOnceTheStoredSessionIsSomeoneElses", async () => {
    const reply = deferred<Response>();
    const started = deferred<void>();
    const { client, session, calls, lost } = setup((call) => {
      if (call.path !== "/x") return twoUsers(call);
      started.resolve();
      return reply.promise;
    });
    await client.pinLogin("9000000000", "1234");

    const request = failure(client.request("PUT", "/x", {}, { asUser: 7 }));
    await started.promise;
    await session.save(bela);
    reply.resolve(json(401, {}));

    expect((await request).status).toBe(401);
    expect(sent(calls)).toEqual([["/x", "Bearer a1"]]);
    expect(lost).not.toHaveBeenCalled();
  });
});

describe("login and logout", () => {
  it("refreshTokenIsStoredInIndexedDbNotLocalStorage", async () => {
    const { client, session, calls } = setup(() => json(200, authResponse(1)));

    const response = await client.pinLogin("9000000000", "1234");

    expect(response.token).toBe("a1");
    expect(calls[0]).toMatchObject({
      path: "/api/v1/auth/pin-login",
      method: "POST",
      body: { phone: "9000000000", pin: "1234" },
    });
    expect(localStorage.length).toBe(0);
    expect(await session.load()).toEqual({ ...asha, refreshToken: "r1" });
    expect(getAccessToken()).toBe("a1");
  });

  // A booking names the customer profile it is for: the login hands it out, the
  // customer screens read it back from the session, as the README describes.
  it("keepsACustomersCustomerIdAndRenewsItWithTheTokens", async () => {
    const customer = (n: number) => ({ ...authResponse(n, 9), role: "CUSTOMER", name: "Meena", customerId: 41 });
    const { client, session } = setup((call) => json(200, call.path === REFRESH ? customer(2) : customer(1)));

    await client.emailLogin("meena@example.org", "secret");
    expect(await session.load()).toEqual({
      userId: 9,
      role: "CUSTOMER",
      name: "Meena",
      refreshToken: "r1",
      customerId: 41,
    });

    setAccessToken(null);
    await client.request("GET", "/api/v1/skills");
    expect(await session.load()).toMatchObject({ refreshToken: "r2", customerId: 41 });
  });

  it("emailLoginSavesTheSession", async () => {
    const { client, session, calls } = setup(() => json(200, authResponse(1)));

    await client.emailLogin("a@example.org", "secret");

    expect(calls[0]).toMatchObject({
      path: "/api/v1/auth/login",
      body: { email: "a@example.org", password: "secret" },
    });
    expect(await session.load()).toEqual(asha);
    expect(getAccessToken()).toBe("a1");
  });

  it("registerSignsTheNewCustomerInAsALoginDoes", async () => {
    const customer = { ...authResponse(1, 9), role: "CUSTOMER", name: "Meena", customerId: 41 };
    const { client, session, calls } = setup(() => json(201, customer));

    await client.register("Meena", "meena@example.org", "longenough");

    expect(calls[0]).toMatchObject({
      path: "/api/v1/auth/register",
      method: "POST",
      body: { name: "Meena", email: "meena@example.org", password: "longenough" },
    });
    expect(calls[0].headers.get("Authorization")).toBeNull();
    expect(await session.load()).toEqual({ userId: 9, role: "CUSTOMER", name: "Meena", refreshToken: "r1", customerId: 41 });
    expect(getAccessToken()).toBe("a1");
  });

  it("aRefusedRegisterStoresNothing", async () => {
    const { client, session } = setup(() => json(400, { message: "Email already registered: meena@example.org" }));

    const e = await failure(client.register("Meena", "meena@example.org", "longenough"));

    expect(e.status).toBe(400);
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
  });

  // /login/ can be opened while someone is signed in, e.g. on a shared phone.
  it.each<[string, string | null, string[]]>([
    ["with their access token held", "a1", [LOGOUT]],
    ["after a restart", null, [REFRESH, LOGOUT]],
  ])("loginOverAnotherUsersSessionForgetsAndRevokesThem, %s", async (_name, token, revocation) => {
    const { client, session, calls, lost } = setup((call) => {
      if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(9, 8));
      if (call.path === REFRESH) return json(200, authResponse(2));
      return new Response(null, { status: 204 });
    });
    await session.save(asha);
    setAccessToken(token, token ? 7 : null);
    await session.keepSaved(7, "/api/v1/me/evidence", [{ id: "e1" }]);
    const unsent = { id: "o1", ownerUserId: 7, stage: "DRAFT_PENDING" };
    await (await openDb()).put("outbox", unsent as never);

    await client.pinLogin("9000000001", "1234");
    await settle();

    expect(await session.load()).toMatchObject({ userId: 8, refreshToken: "r9" });
    expect(getAccessToken()).toBe("a9");
    expect(await session.loadSaved(7, "/api/v1/me/evidence")).toBeUndefined();
    // Asha's unsent work stays for her next login.
    expect(await (await openDb()).get("outbox", "o1")).toEqual(unsent);
    expect(calls.map((c) => c.path).slice(1)).toEqual(revocation);
    const revoked = calls.find((c) => c.path === LOGOUT)!;
    expect(revoked.body).toEqual({ refreshToken: token ? "r1" : "r2" });
    expect(revoked.headers.get("Authorization")).toBe(token ? "Bearer a1" : "Bearer a2");
    expect(lost).not.toHaveBeenCalled();
  });

  it("loginAsTheSameUserKeepsTheirSavedData", async () => {
    const { client, session, calls } = setup(() => json(200, authResponse(9)));
    await session.save(asha);
    setAccessToken("a1", 7);
    await session.keepSaved(7, "/api/v1/me/evidence", [{ id: "e1" }]);

    await client.pinLogin("9000000000", "1234");
    await settle();

    expect(await session.loadSaved(7, "/api/v1/me/evidence")).toEqual([{ id: "e1" }]);
    expect(calls.map((c) => c.path)).toEqual(["/api/v1/auth/pin-login"]);
    expect(await session.load()).toMatchObject({ userId: 7, refreshToken: "r9" });
  });

  it.each<[string, Handler]>([
    ["succeeds", () => new Response(null, { status: 204 })],
    ["answers 401", () => json(401, {})],
    ["rejects", () => Promise.reject(new TypeError("Failed to fetch"))],
  ])("logoutRevokesThenClears when the call %s", async (_name, handler) => {
    const { client, session, calls, lost } = setup(handler);
    await session.save(asha);
    setAccessToken("a1");

    await client.logout();
    await settle();

    expect(calls.map((c) => c.path)).toEqual([LOGOUT]);
    expect(calls[0].method).toBe("POST");
    expect(calls[0].body).toEqual({ refreshToken: "r1" });
    expect(calls[0].headers.get("Authorization")).toBe("Bearer a1");
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
    expect(lost).not.toHaveBeenCalled();
  });

  it("logoutDuringARefreshRevokesTheRotatedTokenAndStaysLoggedOut", async () => {
    const reply = deferred<Response>();
    const started = deferred<void>();
    const { client, session, calls } = setup((call) => {
      if (call.path === REFRESH) {
        started.resolve();
        return reply.promise;
      }
      return call.path === LOGOUT ? new Response(null, { status: 204 }) : expiredToken(call);
    });
    await session.save(asha);

    const pending = client.request("GET", "/x").catch((e) => e);
    await started.promise;
    const loggedOut = client.logout();
    reply.resolve(json(200, authResponse(2)));
    await Promise.all([pending, loggedOut]);
    await settle();

    expect(calls.find((c) => c.path === LOGOUT)?.body).toEqual({ refreshToken: "r2" });
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
  });

  it("logoutAfterRestartRefreshesThenRevokes", async () => {
    const { client, session, calls, lost } = setup((call) =>
      call.path === REFRESH ? json(200, authResponse(2)) : new Response(null, { status: 204 }),
    );
    await session.save(asha);

    await client.logout();
    await settle();

    expect(calls.map((c) => c.path)).toEqual([REFRESH, LOGOUT]);
    expect(calls[0].body).toEqual({ refreshToken: "r1" });
    expect(calls[1].body).toEqual({ refreshToken: "r2" });
    expect(calls[1].headers.get("Authorization")).toBe("Bearer a2");
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
    expect(lost).not.toHaveBeenCalled();
  });

  it.each<[string, Handler]>([
    ["rejects", () => Promise.reject(new TypeError("Failed to fetch"))],
    ["answers 401", () => json(401, {})],
    ["answers 503", () => json(503, {})],
  ])("logoutAfterRestartStillClearsWhenTheRefresh %s", async (_name, handler) => {
    const { client, session, calls } = setup(handler);
    await session.save(asha);

    await client.logout();
    await settle();

    expect(calls.map((c) => c.path)).toEqual([REFRESH]);
    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
  });

  it.each(["after a restart", "with a refresh already running"])(
    "logoutPendingThenOtherLoginKeepsTheNewSession, %s",
    async (when) => {
      const reply = deferred<Response>();
      const started = deferred<void>();
      const { client, session, calls, lost } = setup((call) => {
        if (call.path === REFRESH) {
          started.resolve();
          return reply.promise;
        }
        if (call.path === "/api/v1/auth/pin-login") return json(200, authResponse(9, 8));
        return call.path === LOGOUT ? new Response(null, { status: 204 }) : json(401, {});
      });
      await session.save(asha);
      let pending: Promise<unknown> = Promise.resolve();
      if (when === "with a refresh already running") {
        setAccessToken("a1");
        pending = failure(client.request("GET", "/x"));
        await started.promise;
      }

      const loggedOut = client.logout();
      await started.promise;
      await client.pinLogin("9000000001", "1234");
      reply.resolve(json(200, authResponse(2)));
      await Promise.all([pending, loggedOut]);
      await settle();

      expect(await session.load()).toMatchObject({ userId: 8, refreshToken: "r9" });
      expect(getAccessToken()).toBe("a9");
      const revoked = calls.filter((c) => c.path === LOGOUT);
      expect(revoked.map((c) => [c.body, c.headers.get("Authorization")])).toEqual([
        [{ refreshToken: "r2" }, "Bearer a2"],
      ]);
      expect(lost).not.toHaveBeenCalled();
    },
  );

  it.each<[string, string | null]>([
    ["refresh after a restart", null],
    ["logout call", "a1"],
  ])("logoutClearsLocallyEvenIfNetworkHangs: the %s", async (_name, token) => {
    const { client, session } = setup(hang);
    await session.save(asha);
    setAccessToken(token);

    let resolved = false;
    void client.logout().then(() => (resolved = true));
    await settle();

    expect(await session.load()).toBeNull();
    expect(getAccessToken()).toBeNull();
    expect(resolved).toBe(true);
  });

  it("logoutClearsLocallyEvenIfNetworkHangs: a refresh already running", async () => {
    const started = deferred<void>();
    const { client, session } = setup(() => {
      started.resolve();
      return hang();
    });
    await session.save(asha);
    void client.request("GET", "/x").catch(() => {});
    await started.promise;

    let resolved = false;
    void client.logout().then(() => (resolved = true));
    await settle();

    expect(await session.load()).toBeNull();
    expect(resolved).toBe(true);
  });

  it.each([0, 1, 2, 3, 4, 5, 6, 8, 10, 14])(
    "aRefreshAnsweringAsLogoutStartsNeverRestoresTheSession (%i microtasks)",
    async (ticks) => {
      const reply = deferred<Response>();
      const started = deferred<void>();
      const { client, session } = setup((call) => {
        if (call.path !== REFRESH) return new Response(null, { status: 204 });
        started.resolve();
        return reply.promise;
      });
      await session.save(asha);
      const pending = client.request("GET", "/x").catch(() => {});
      await started.promise;

      reply.resolve(json(200, authResponse(2)));
      for (let i = 0; i < ticks; i++) await null;
      await client.logout();
      await pending;
      await settle();

      expect(await session.load()).toBeNull();
      expect(getAccessToken()).toBeNull();
    },
  );

  it.each(["after a restart", "with a refresh already running"])(
    "deliberateLogoutDoesNotFireSessionLost when the refresh is refused, %s",
    async (when) => {
      const reply = deferred<Response>();
      const started = deferred<void>();
      const { client, session, lost } = setup((call) => {
        if (call.path !== REFRESH) return json(401, {});
        started.resolve();
        return reply.promise;
      });
      await session.save(asha);
      let pending: Promise<unknown> = Promise.resolve();
      if (when === "with a refresh already running") {
        pending = failure(client.request("GET", "/x"));
        await started.promise;
      }

      const loggedOut = client.logout();
      await started.promise;
      reply.resolve(json(401, {}));
      await Promise.all([pending, loggedOut]);
      await settle();

      expect(lost).not.toHaveBeenCalled();
    },
  );
});

describe("classify", () => {
  it("classifyMapsStatuses", () => {
    const of = (status: number) => classify(new ApiError(status, null));
    expect([400, 403, 404, 409].map(of)).toEqual(Array(4).fill("permanent"));
    expect(of(401)).toBe("auth");
    expect([408, 429, 500, 503].map(of)).toEqual(Array(4).fill("transient"));
    expect(classify(new TypeError("Failed to fetch"))).toBe("network");
  });
});

describe("timeoutMs", () => {
  /** A request that only ends when it is aborted, as fetch does. */
  const stuck = (init: RequestInit) =>
    new Promise<Response>((_resolve, reject) =>
      init.signal?.addEventListener("abort", () => reject(init.signal!.reason)),
    );

  afterEach(() => {
    vi.useRealTimers();
  });

  async function timesOut(client: ApiClient, path: string, opts: object, sent: () => boolean, timersLeft = 0) {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    let error: unknown;
    const request = client.request("GET", path, undefined, { ...opts, timeoutMs: 30_000 }).catch((e) => (error = e));
    // Not vi.waitFor, which would move the fake timers on.
    while (!sent()) await new Promise((resolve) => setImmediate(resolve));
    await vi.advanceTimersByTimeAsync(29_999);
    expect(error).toBeUndefined();
    await vi.advanceTimersByTimeAsync(1);
    await request;
    expect(classify(error)).toBe("network");
    expect(vi.getTimerCount()).toBe(timersLeft);
  }

  it("aHungRequestTimesOutAsANetworkError", async () => {
    for (const opts of [{}, { auth: false }, { asUser: 7 }]) {
      let sent = false;
      const fetchImpl = ((_url: string, init: RequestInit) => ((sent = true), stuck(init))) as typeof fetch;
      setAccessToken("a1", 7);
      await timesOut(new ApiClient(BASE, new SessionStore(), fetchImpl), "/x", opts, () => sent);
      vi.useRealTimers();
    }
  });

  it("aHungRefreshTimesOutTheRequestButIsNotAborted", async () => {
    let refresh: RequestInit | undefined;
    const fetchImpl = ((_url: string, init: RequestInit) => ((refresh = init), stuck(init))) as typeof fetch;
    const session = new SessionStore();
    await session.save(asha);

    // The refresh's own, longer deadline is still running.
    await timesOut(new ApiClient(BASE, session, fetchImpl), "/x", {}, () => refresh !== undefined, 1);

    // Cutting a refresh off could lose the rotated token and log the worker out.
    expect(refresh!.signal?.aborted).not.toBe(true);
  });

  // Every caller joins the one refresh, the outbox included: a hung one held them all.
  it("aHungRefreshGivesUpAfterSixtySecondsAndKeepsTheSession", async () => {
    const refreshes: RequestInit[] = [];
    const fetchImpl = ((url: string, init: RequestInit) => {
      if (url.endsWith(REFRESH)) {
        refreshes.push(init);
        return stuck(init);
      }
      return Promise.resolve(json(401, {}));
    }) as typeof fetch;
    const session = new SessionStore();
    await session.save(asha);
    const client = new ApiClient(BASE, session, fetchImpl);
    const lost = vi.fn();
    client.onSessionLost(lost);

    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    let error: unknown;
    const request = client.request("GET", "/x").catch((e) => (error = e));
    while (refreshes.length === 0) await new Promise((resolve) => setImmediate(resolve));
    await vi.advanceTimersByTimeAsync(59_999);
    expect(error).toBeUndefined();
    await vi.advanceTimersByTimeAsync(1);
    await request;

    expect(classify(error)).toBe("network");
    expect(refreshes[0].signal?.aborted).toBe(true);
    expect(await session.load()).toEqual(asha);
    expect(lost).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);

    // Not joined again: the next request starts a refresh of its own.
    void client.request("GET", "/x").catch(() => {});
    while (refreshes.length === 1) await new Promise((resolve) => setImmediate(resolve));
    expect(refreshes).toHaveLength(2);
  });
});
