import "fake-indexeddb/auto";
import { deleteDB } from "idb";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { ApiError, classify } from "../api/errors";
import { openDb } from "../db";
import { SessionStore, setAccessToken } from "../session/session";
import { Outbox, type OutboxItem, type Stage } from "./outbox";

// Passes through; lets a test see how a failure was classified.
vi.mock("../api/errors", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../api/errors")>();
  return { ...actual, classify: vi.fn(actual.classify) };
});

const ASHA = 7;
const BELA = 8;
const START = Date.parse("2026-12-24T10:00:00.000Z");
const DAY = 24 * 60 * 60 * 1000;

type Body = Record<string, unknown>;

/**
 * A stand-in for the backend and storage with the 1A endpoints' idempotency
 * rules. `calls` records every network step in order. `before` can reject a
 * step before it takes effect; `after` can lose the answer once it has.
 */
function fakeServer() {
  const calls: string[] = [];
  const bodies: Body[] = [];
  const headers: Record<string, string>[] = [];
  const evidence = new Map<string, { content: string; media: Set<string>; objects: Set<string>; submitted: boolean }>();
  const server = {
    calls,
    bodies,
    headers,
    evidence,
    before: undefined as ((call: string) => void | Promise<void>) | undefined,
    after: undefined as ((call: string) => void | Promise<void>) | undefined,
    api: {
      async request(method: string, path: string, body?: unknown) {
        const [, id, action] = /^\/api\/v1\/evidence\/([^/]+)(?:\/(.+))?$/.exec(path)!;
        const call = `${method} ${action ?? "evidence"} ${id}`;
        calls.push(call);
        bodies.push(body as Body);
        await server.before?.(call);
        let answer: unknown = {};
        const row = evidence.get(id);
        if (method === "PUT") {
          const content = JSON.stringify(body);
          if (row && row.content !== content) throw new ApiError(409, { message: "different content" });
          if (!row) evidence.set(id, { content, media: new Set(), objects: new Set(), submitted: false });
        } else if (action === "media-uploads") {
          if (row!.submitted) throw new ApiError(409, { message: "Photos can only be added to a draft" });
          const { mediaId } = body as { mediaId: string };
          row!.media.add(mediaId);
          answer = {
            mediaId,
            uploadUrl: `http://storage.test/${id}/${mediaId}?n=${calls.length}`,
            method: "PUT",
            headers: { "Content-Type": "image/jpeg" },
            expiresAt: "2026-12-24T10:05:00Z",
          };
        } else {
          if (row!.media.size !== row!.objects.size) throw new ApiError(409, { message: "not uploaded" });
          row!.submitted = true;
        }
        await server.after?.(call);
        return answer as never;
      },
    } as unknown as ApiClient,
    storageStatus: [] as number[],
    urls: [] as string[],
    async putBytes(url: string, _blob: Blob, sent: Record<string, string>, method?: string) {
      const [, id, mediaId] = /storage\.test\/([^/]+)\/([^?]+)/.exec(url)!;
      const call = `${method} bytes ${mediaId}`;
      calls.push(call);
      server.urls.push(url);
      headers.push(sent);
      await server.before?.(call);
      const status = server.storageStatus.shift() ?? 200;
      if (status < 300) evidence.get(id)!.objects.add(mediaId);
      await server.after?.(call);
      return new Response(null, { status });
    },
  };
  return server;
}

let server: ReturnType<typeof fakeServer>;
let clock: number;
let user: number | null;

const now = () => clock;
const makeOutbox = () =>
  new Outbox(openDb, server.api, now, server.putBytes, async () => user);

/** Waits without moving fake timers, as vi.waitFor would. */
async function until(done: () => boolean) {
  while (!done()) await new Promise((resolve) => setImmediate(resolve));
}

const jpeg = (n: number) => new Blob([new Uint8Array(n)], { type: "image/jpeg" });

async function capture(outbox: Outbox, extra: Partial<Parameters<Outbox["enqueue"]>[0]> = {}) {
  return outbox.enqueue({ ownerUserId: ASHA, taskId: 3, note: "tap", photos: [jpeg(10), jpeg(20)], ...extra });
}

const only = async (outbox: Outbox, owner = ASHA): Promise<OutboxItem> => {
  const items = await outbox.list(owner);
  expect(items).toHaveLength(1);
  return items[0];
};
const find = async (outbox: Outbox, id: string) => (await outbox.list(ASHA)).find((i) => i.id === id)!;
const blobCount = async () => (await openDb()).count("photos");

/** The calls for one item with two photos, in order. */
function expectedCalls(item: OutboxItem) {
  const [a, b] = item.photos;
  return [
    `PUT evidence ${item.id}`,
    `POST media-uploads ${item.id}`,
    `PUT bytes ${a.mediaId}`,
    `POST media-uploads ${item.id}`,
    `PUT bytes ${b.mediaId}`,
    `POST submit ${item.id}`,
  ];
}

beforeEach(async () => {
  await deleteDB("hunarsetu");
  server = fakeServer();
  clock = START;
  user = ASHA;
  setAccessToken(null);
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("Outbox", () => {
  it("happyPathMakesExactlyTheExpectedCalls", async () => {
    const outbox = makeOutbox();
    const sending: (string | null)[] = [];
    outbox.subscribe(({ activeId }) => sending.push(activeId));
    const id = await capture(outbox);
    const queued = await only(outbox);
    expect(queued).toMatchObject({ id, stage: "DRAFT_PENDING", attempts: 0, deviceCapturedAt: "2026-12-24T10:00:00.000Z" });
    expect(await blobCount()).toBe(2);

    clock += 60_000;
    await outbox.drain(ASHA);

    expect(server.calls).toEqual(expectedCalls(queued));
    expect(server.bodies[0]).toEqual({ taskId: 3, note: "tap", deviceCapturedAt: "2026-12-24T10:00:00.000Z" });
    expect(server.bodies[1]).toEqual({ mediaId: queued.photos[0].mediaId, contentType: "image/jpeg", bytes: 10 });
    expect(server.headers[0]).toEqual({ "Content-Type": "image/jpeg" });
    expect((await only(outbox)).stage).toBe("DONE");
    expect(await blobCount()).toBe(0);
    expect(sending).toContain(id);
    expect(sending.at(-1)).toBeNull();
    expect(outbox.activeId).toBeNull();
  });

  it("retriedDrainAfterSuccessSendsNothing", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    await outbox.drain(ASHA);
    const sent = server.calls.length;

    clock += DAY;
    await outbox.drain(ASHA);
    await makeOutbox().drain(ASHA);

    expect(server.calls).toHaveLength(sent);
  });

  // The server has applied the step when the answer is lost. "throw": the call
  // fails. "kill": the app dies, so nothing more runs or is written.
  const crashPoints: [string, number, Stage][] = [
    ["PUT evidence", 1, "DRAFT_PENDING"],
    ["POST media-uploads", 1, "PHOTOS_PENDING"],
    ["PUT bytes", 1, "PHOTOS_PENDING"],
    ["POST media-uploads", 2, "PHOTOS_PENDING"],
    ["PUT bytes", 2, "PHOTOS_PENDING"],
    ["POST submit", 1, "SUBMIT_PENDING"],
  ];

  it("resumesFromEveryStageAfterACrash", async () => {
    for (const mode of ["throw", "kill"]) {
      for (const [step, nth, stage] of crashPoints) {
        const label = `${mode} at ${step} #${nth}`;
        await deleteDB("hunarsetu");
        server = fakeServer();
        clock = START;
        let seen = 0;
        let reached!: () => void;
        const crashed = new Promise<void>((resolve) => (reached = resolve));
        server.after = (call) => {
          if (!call.startsWith(step) || ++seen !== nth) return;
          reached();
          if (mode === "kill") return new Promise<void>(() => {});
          throw new TypeError("connection lost");
        };
        const first = makeOutbox();
        const id = await capture(first);
        void first.drain(ASHA);
        await crashed;
        if (mode === "throw") await first.drain(ASHA);
        const left = await only(first);
        expect(left.stage, label).toBe(stage);

        server.after = undefined;
        clock += 10 * 60_000;
        const second = makeOutbox();
        await second.drain(ASHA);

        const item = await only(second);
        expect(item.stage, label).toBe("DONE");
        expect([...server.evidence.keys()], label).toEqual([id]);
        const row = server.evidence.get(id)!;
        expect(row.submitted, label).toBe(true);
        expect([...row.media].sort(), label).toEqual(item.photos.map((p) => p.mediaId).sort());
        expect(await blobCount(), label).toBe(0);
        // A finished step is only repeated if its answer never got recorded.
        const repeats = server.calls.filter((c) => c === `PUT evidence ${id}`).length;
        expect(repeats, label).toBe(step === "PUT evidence" ? 2 : 1);
      }
    }
  });

  it("expiredUploadUrlGetsAFreshOneAndRetries", async () => {
    const outbox = makeOutbox();
    const id = await capture(outbox, { photos: [jpeg(10)] });
    server.storageStatus = [403];

    vi.mocked(classify).mockClear();
    await outbox.drain(ASHA);

    // Not "network": coming back online does not renew a URL.
    expect(vi.mocked(classify).mock.results.map((r) => r.value)).toEqual(["transient"]);
    const after = await only(outbox);
    expect(after).toMatchObject({ stage: "PHOTOS_PENDING", attempts: 1, nextAttemptAt: START + 10_000 });
    expect(after.photos[0].uploaded).toBe(false);

    clock += 10_000;
    await outbox.drain(ASHA);

    const reserves = server.bodies.filter((b) => b && "mediaId" in b);
    expect(reserves).toHaveLength(2);
    expect(reserves[1].mediaId).toBe(reserves[0].mediaId);
    expect(server.urls[1]).not.toBe(server.urls[0]);
    expect((await find(outbox, id)).stage).toBe("DONE");
  });

  it("serverErrorBacksOffExponentiallyCappedAtFiveMinutes", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    server.before = () => {
      throw new ApiError(503, { message: "busy" });
    };

    const delays = [10, 20, 40, 80, 160, 300, 300];
    for (const [i, seconds] of delays.entries()) {
      await outbox.drain(ASHA);
      const item = await only(outbox);
      expect(item).toMatchObject({ stage: "DRAFT_PENDING", attempts: i + 1 });
      expect(item.nextAttemptAt - clock).toBe(seconds * 1000);
      // Not due yet: nothing is sent.
      clock = item.nextAttemptAt - 1;
      await outbox.drain(ASHA);
      expect(server.calls).toHaveLength(i + 1);
      clock = item.nextAttemptAt;
    }
  });

  it("permanentErrorFailsOnlyThatItem", async () => {
    const outbox = makeOutbox();
    const bad = await capture(outbox);
    clock += 1;
    const good = await capture(outbox);
    server.before = (call) => {
      if (call === `PUT evidence ${bad}`) throw new ApiError(400, null);
    };

    await outbox.drain(ASHA);

    expect(await find(outbox, bad)).toMatchObject({ stage: "FAILED", lastError: "HTTP 400" });
    expect((await find(outbox, good)).stage).toBe("DONE");
    // The failed item keeps its photos until it is discarded.
    expect(await blobCount()).toBe(2);
    await outbox.discard(bad);
    expect(await outbox.list(ASHA)).toHaveLength(1);
    expect(await blobCount()).toBe(0);
  });

  it("withdrawn409BecomesFailedWithTheMessage", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    server.before = () => {
      throw new ApiError(409, { message: "Evidence was withdrawn" });
    };

    await outbox.drain(ASHA);
    clock += DAY;
    await outbox.drain(ASHA);

    expect(await only(outbox)).toMatchObject({ stage: "FAILED", lastError: "Evidence was withdrawn" });
    expect(server.calls).toHaveLength(1);
  });

  it("authErrorStopsWithoutChangingTheItem", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    clock += 1;
    await capture(outbox);
    const before = await outbox.list(ASHA);
    server.before = () => {
      throw new ApiError(401, null);
    };

    await outbox.drain(ASHA);

    expect(await outbox.list(ASHA)).toEqual(before);
    expect(server.calls).toHaveLength(1);
  });

  it("itemsOnlyDrainForTheirOwner", async () => {
    const outbox = makeOutbox();
    const ashas = await capture(outbox);
    user = BELA;
    const belas = await capture(outbox, { ownerUserId: BELA });

    await outbox.drain(BELA);
    // Even if asked for Asha's queue while Bela is signed in.
    await outbox.drain(ASHA);

    expect(server.calls.filter((c) => c.includes(ashas))).toEqual([]);
    expect([...server.evidence.keys()]).toEqual([belas]);
    expect((await only(outbox)).stage).toBe("DRAFT_PENDING");

    user = ASHA;
    await outbox.drain(ASHA);
    expect((await only(outbox)).stage).toBe("DONE");
  });

  it("drainStopsWhenTheUserChangesMidRun", async () => {
    for (const [step, calls, stage] of [
      ["PUT evidence", 1, "PHOTOS_PENDING"],
      ["POST media-uploads", 2, "PHOTOS_PENDING"],
      ["PUT bytes", 3, "PHOTOS_PENDING"],
    ] as const) {
      await deleteDB("hunarsetu");
      server = fakeServer();
      user = ASHA;
      const outbox = makeOutbox();
      await capture(outbox);
      clock += 1;
      await capture(outbox);
      server.after = (call) => {
        if (call.startsWith(step)) user = BELA;
      };

      await outbox.drain(ASHA);

      expect(server.calls, step).toHaveLength(calls);
      expect((await outbox.list(ASHA))[0], step).toMatchObject({ stage, attempts: 0 });
    }
    // A refusal that arrives after the switch says nothing about the item.
    await deleteDB("hunarsetu");
    server = fakeServer();
    user = ASHA;
    const outbox = makeOutbox();
    await capture(outbox);
    server.before = () => {
      user = BELA;
      throw new ApiError(403, { message: "not yours" });
    };
    await outbox.drain(ASHA);
    expect(await only(outbox)).toMatchObject({ stage: "DRAFT_PENDING", attempts: 0 });
  });

  it("concurrentDrainsShareOneRun", async () => {
    const outbox = makeOutbox();
    await capture(outbox);

    const first = outbox.drain(ASHA);
    const second = outbox.drain(ASHA);
    expect(second).toBe(first);
    await Promise.all([first, second]);

    expect(server.calls.filter((c) => c.startsWith("PUT evidence"))).toHaveLength(1);
  });

  it("enqueueIsAtomic", async () => {
    const outbox = makeOutbox();
    // The second blob can't be stored, as when the phone runs out of space.
    const unstorable = { size: 1, type: "image/jpeg", nope: () => {} } as unknown as Blob;

    await expect(capture(outbox, { photos: [jpeg(10), unstorable] })).rejects.toMatchObject({
      name: "DataCloneError",
    });

    expect(await outbox.list(ASHA)).toEqual([]);
    expect(await blobCount()).toBe(0);
  });

  it("enqueueRejectsWhatTheServerWouldRefuse", async () => {
    const outbox = makeOutbox();
    const cases: [string, Partial<Parameters<Outbox["enqueue"]>[0]>][] = [
      ["NO_PHOTOS", { photos: [] }],
      ["TOO_MANY_PHOTOS", { photos: [1, 2, 3, 4, 5].map(jpeg) }],
      ["PHOTO_TOO_LARGE", { photos: [jpeg(10), jpeg(2_097_153)] }],
      ["PHOTO_EMPTY", { photos: [jpeg(0)] }],
      ["PHOTO_NOT_JPEG", { photos: [new Blob(["x"], { type: "image/png" })] }],
      ["NOTE_TOO_LONG", { note: "a".repeat(501) }],
    ];
    for (const [code, input] of cases) {
      await expect(capture(outbox, input), code).rejects.toMatchObject({ name: "EnqueueRejected", code });
    }
    expect(await outbox.list(ASHA)).toEqual([]);
    expect(await blobCount()).toBe(0);

    // The limits themselves are allowed.
    const photos = [1, 2, 3, 2_097_152].map(jpeg);
    await capture(outbox, { photos, note: "a".repeat(500) });
    expect((await only(outbox)).photos).toHaveLength(4);
  });

  it("refreshMisrouteNeverFailsTheItems", async () => {
    for (const status of [404, 405, 409, 422]) {
      await deleteDB("hunarsetu");
      const fetchImpl = (async () => Response.json({ message: "no such route" }, { status })) as typeof fetch;
      const session = new SessionStore();
      await session.save({ userId: ASHA, role: "WORKER", name: "Asha", refreshToken: "r1" });
      const api = new ApiClient("http://api.test", session, fetchImpl);
      const outbox = new Outbox(openDb, api, now);
      await capture(outbox);
      clock += 1;
      await capture(outbox);

      await outbox.drain(ASHA);

      const items = await outbox.list(ASHA);
      expect(items.map((i) => i.stage), `${status}`).toEqual(["DRAFT_PENDING", "DRAFT_PENDING"]);
      // The run stopped to try again later.
      expect(items.map((i) => i.attempts), `${status}`).toEqual([1, 0]);
      expect(await session.load(), `${status}`).not.toBeNull();
    }
  });

  it("doneItemsArePrunedAfterSevenDays", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    // Sent long after capture: the week runs from when it was sent.
    clock += 30 * DAY;
    await outbox.drain(ASHA);

    clock += 7 * DAY;
    await outbox.drain(ASHA);
    expect((await only(outbox)).stage).toBe("DONE");

    clock += 1;
    await outbox.drain(ASHA);
    expect(await outbox.list(ASHA)).toEqual([]);
  });

  it("aSecondTabCannotUndoWhatTheFirstFinished", async () => {
    const tabA = makeOutbox();
    const tabB = makeOutbox();
    await capture(tabA, { photos: [jpeg(10)] });
    // Tab B's reservation is held until tab A has submitted, so it gets a 409.
    let release!: () => void;
    const held = new Promise<void>((resolve) => (release = resolve));
    let reached!: () => void;
    const reserving = new Promise<void>((resolve) => (reached = resolve));
    server.before = (call) => {
      if (!call.startsWith("POST media-uploads")) return;
      server.before = undefined;
      reached();
      return held;
    };

    const b = tabB.drain(ASHA);
    await reserving;
    await tabA.drain(ASHA);
    release();
    await b;

    expect((await only(tabA)).stage).toBe("DONE");
  });

  it("tabsTakeTurnsWhereTheBrowserHasLocks", async () => {
    const queues = new Map<string, Promise<unknown>>();
    vi.stubGlobal("navigator", {
      locks: {
        request(name: string, run: () => Promise<unknown>) {
          const next = (queues.get(name) ?? Promise.resolve()).then(run);
          queues.set(name, next.catch(() => {}));
          return next;
        },
      },
    });
    const tabA = makeOutbox();
    await capture(tabA);

    await Promise.all([tabA.drain(ASHA), makeOutbox().drain(ASHA)]);

    expect(server.calls).toHaveLength(6);
  });

  it("discardRefusesUnsentItemsAndNeverResurrectsOne", async () => {
    const outbox = makeOutbox();
    const id = await capture(outbox);
    await expect(outbox.discard(id)).rejects.toThrow();
    expect(await blobCount()).toBe(2);

    server.before = () => {
      throw new ApiError(400, null);
    };
    await outbox.drain(ASHA);
    await outbox.discard(id);
    await outbox.discard(id);
    expect(await outbox.list(ASHA)).toEqual([]);
    expect(await blobCount()).toBe(0);
  });

  it("aMissingPhotoFailsTheItemInsteadOfBlockingTheQueue", async () => {
    const outbox = makeOutbox();
    const broken = await capture(outbox);
    clock += 1;
    const good = await capture(outbox);
    const item = await find(outbox, broken);
    await (await openDb()).delete("photos", `${broken}/${item.photos[0].mediaId}`);

    await outbox.drain(ASHA);

    expect((await find(outbox, broken)).stage).toBe("FAILED");
    expect((await find(outbox, good)).stage).toBe("DONE");
  });

  it("aClockSetBackDoesNotStrandAnItem", async () => {
    const outbox = makeOutbox();
    await capture(outbox);
    server.before = () => {
      throw new TypeError("offline");
    };
    await outbox.drain(ASHA);
    server.before = undefined;

    clock -= 30 * DAY;
    await outbox.drain(ASHA);

    expect((await only(outbox)).stage).toBe("DONE");
  });

  it("otherTabsTokenNeverSendsThisOwnersEvidence", async () => {
    const sent: string[] = [];
    const tokens: Record<string, [string, number]> = { "pin-login": ["asha", ASHA], refresh: ["bela", BELA] };
    const fetchImpl = (async (url: string, init: RequestInit) => {
      const auth = /\/auth\/(.+)$/.exec(url)?.[1];
      if (auth) {
        const [token, userId] = tokens[auth];
        return Response.json({ token, userId, refreshToken: `r-${token}`, role: "WORKER", name: token });
      }
      sent.push(new Headers(init.headers).get("Authorization")!);
      const reserve = url.endsWith("/media-uploads");
      return Response.json(reserve ? { uploadUrl: "http://storage.test/p", method: "PUT", headers: {} } : {});
    }) as typeof fetch;
    const session = new SessionStore();
    const api = new ApiClient("http://api.test", session, fetchImpl);
    const put = async () => new Response(null);
    // This tab holds Asha's access token.
    await api.pinLogin("9000000000", "1234");

    // The user changes between the outbox's check and the send.
    const racing = new Outbox(openDb, api, now, put, async () => BELA);
    await capture(racing, { ownerUserId: BELA, photos: [jpeg(10)] });
    await racing.drain(BELA);

    expect(sent).toEqual([]);
    expect(await only(racing, BELA)).toMatchObject({ stage: "DRAFT_PENDING", attempts: 0 });

    // Another tab has logged Asha out and Bela in.
    await session.save({ userId: BELA, role: "WORKER", name: "Bela", refreshToken: "r-old" });
    const outbox = new Outbox(openDb, api, now, put);
    await outbox.drain(BELA);

    expect(sent).toEqual(["Bearer bela", "Bearer bela", "Bearer bela"]);
    expect((await only(outbox, BELA)).stage).toBe("DONE");
  });

  it("onlineWakesOnlyNetworkWaitingItems", async () => {
    const outbox = makeOutbox();
    // Due one at a time: offline, then a busy server, then a storage fault.
    const offline = await capture(outbox, { photos: [jpeg(10)] });
    clock += 1;
    const busy = await capture(outbox, { photos: [jpeg(10)] });
    clock += 1;
    const storage = await capture(outbox, { photos: [jpeg(10)] });
    server.before = (call) => {
      if (call === `PUT evidence ${offline}`) throw new TypeError("offline");
      if (call === `PUT evidence ${busy}`) throw new ApiError(503, null);
    };
    server.storageStatus = [403];
    // A failure that may pass ends the run, so each drain reaches the next item.
    for (let i = 0; i < 3; i++) await outbox.drain(ASHA);
    expect((await find(outbox, offline)).lastErrorKind).toBe("network");
    expect((await find(outbox, busy)).lastErrorKind).toBe("transient");
    expect((await find(outbox, storage)).lastErrorKind).toBe("transient");
    server.before = undefined;

    clock += 1;
    await outbox.wakeNetworkWaiting(BELA);
    expect((await find(outbox, offline)).nextAttemptAt).toBeGreaterThan(clock);
    await outbox.wakeNetworkWaiting(ASHA);
    expect((await find(outbox, offline)).nextAttemptAt).toBe(clock);
    for (const id of [busy, storage]) expect((await find(outbox, id)).nextAttemptAt).toBeGreaterThan(clock);
    await outbox.drain(ASHA);

    const stages = async () => Promise.all([offline, busy, storage].map(async (id) => (await find(outbox, id)).stage));
    expect(await stages()).toEqual(["DONE", "DRAFT_PENDING", "PHOTOS_PENDING"]);
    expect((await find(outbox, offline)).lastErrorKind).toBeUndefined();
  });

  it("anItemWokenDuringARunIsSentByThatRun", async () => {
    const outbox = makeOutbox();
    const first = await capture(outbox);
    server.before = () => {
      throw new TypeError("offline");
    };
    await outbox.drain(ASHA);
    clock += 1;
    const second = await capture(outbox);
    let release!: () => void;
    const held = new Promise<void>((resolve) => (release = resolve));
    let reached!: () => void;
    const onSecond = new Promise<void>((resolve) => (reached = resolve));
    server.before = (call) => {
      if (call !== `PUT evidence ${second}`) return;
      server.before = undefined;
      reached();
      return held;
    };

    const run = outbox.drain(ASHA);
    await onSecond;
    // The signal returns while the run is busy with the other item.
    await outbox.wakeNetworkWaiting(ASHA);
    expect(outbox.drain(ASHA)).toBe(run);
    release();
    await run;

    expect((await find(outbox, first)).stage).toBe("DONE");
  });

  it("recordsAReasonCodeForTheKnownFailures", async () => {
    const outbox = makeOutbox();
    const withdrawn = await capture(outbox);
    clock += 1;
    const missing = await capture(outbox);
    clock += 1;
    const refused = await capture(outbox);
    await (await openDb()).delete("photos", `${missing}/${(await find(outbox, missing)).photos[0].mediaId}`);
    server.before = (call) => {
      if (call === `PUT evidence ${withdrawn}`) throw new ApiError(409, { message: "Evidence was withdrawn" });
      if (call === `PUT evidence ${refused}`) throw new ApiError(409, { message: "different content" });
    };

    await outbox.drain(ASHA);

    expect((await find(outbox, withdrawn)).lastErrorCode).toBe("WITHDRAWN");
    expect((await find(outbox, missing)).lastErrorCode).toBe("PHOTO_MISSING");
    expect(await find(outbox, refused)).toMatchObject({ stage: "FAILED" });
    expect((await find(outbox, refused)).lastErrorCode).toBeUndefined();
  });

  it("apiCallsAreGivenThirtySeconds", async () => {
    const request = vi.spyOn(server.api, "request");
    const outbox = makeOutbox();
    await capture(outbox, { photos: [jpeg(10)] });

    await outbox.drain(ASHA);

    expect(request.mock.calls.map((args) => args[3])).toEqual(
      Array(3).fill({ asUser: ASHA, timeoutMs: 30_000 }),
    );
  });

  it("aHungPhotoUploadTimesOutAfterTwoMinutes", async () => {
    let signal: AbortSignal | undefined;
    vi.stubGlobal("fetch", (_url: string, init: RequestInit) => {
      signal = init.signal!;
      return new Promise((_resolve, reject) => signal!.addEventListener("abort", () => reject(signal!.reason)));
    });
    // The default upload, not the fake server's.
    const outbox = new Outbox(openDb, server.api, now, undefined, async () => user);
    await capture(outbox, { photos: [jpeg(10)] });

    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const run = outbox.drain(ASHA);
    await until(() => signal !== undefined);
    await vi.advanceTimersByTimeAsync(119_999);
    expect(signal!.aborted).toBe(false);
    await vi.advanceTimersByTimeAsync(1);
    await run;

    expect(await only(outbox)).toMatchObject({ stage: "PHOTOS_PENDING", attempts: 1, lastErrorKind: "network" });
  });
});

describe("photos of a finished job", () => {
  it("sendsTheBookingAndTheCustomersPermissionWithTheDraft", async () => {
    const outbox = makeOutbox();
    await capture(outbox, { bookingId: 41, customerAgreedToPhotos: true });

    await outbox.drain(ASHA);

    expect(server.bodies[0]).toMatchObject({ taskId: 3, bookingId: 41, customerAgreedToPhotos: true });
    expect((await only(outbox)).stage).toBe("DONE");
  });

  // Items queued by the last version of the app have neither field.
  it("sendsNeitherForAnOrdinaryCapture", async () => {
    const outbox = makeOutbox();
    await capture(outbox);

    await outbox.drain(ASHA);

    expect(JSON.stringify(server.bodies[0])).not.toMatch(/bookingId|customerAgreedToPhotos/);
  });

  it.each([
    ["bookingTooOld", "BOOKING_TOO_OLD"],
    ["bookingAlreadyHasEvidence", "BOOKING_HAS_EVIDENCE"],
    ["consentDoesNotCoverBookingPhotos", "BOOKING_CONSENT_NOT_COVERED"],
  ])("givesUpOn %s and keeps the photos", async (message, code) => {
    const outbox = makeOutbox();
    await capture(outbox, { bookingId: 41, customerAgreedToPhotos: true });
    server.before = () => {
      throw new ApiError(409, { message });
    };

    await outbox.drain(ASHA);

    expect(await only(outbox)).toMatchObject({ stage: "FAILED", lastErrorCode: code });
    expect(await blobCount()).toBe(2);
  });

  // A message that names something every object has is no code of ours.
  it.each(["toString", "constructor", "__proto__"])("hasNoCodeFor the message %s", async (message) => {
    const outbox = makeOutbox();
    await capture(outbox);
    server.before = () => {
      throw new ApiError(409, { message });
    };

    await outbox.drain(ASHA);

    const item = await only(outbox);
    expect(item.stage).toBe("FAILED");
    expect(item.lastErrorCode).toBeUndefined();
  });
});
