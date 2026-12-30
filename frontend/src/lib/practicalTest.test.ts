import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { ApiError } from "./api/errors";
import type { PracticalTestDto } from "./api/types";
import {
  checkPracticalTest,
  localMinute,
  newestFirst,
  parseScore,
  practicalProblemsFrom,
  toInstant,
  type PracticalFields,
} from "./practicalTest";

// Node rereads TZ whenever it is set, so a test can pick the zone it runs in.
const machineZone = process.env.TZ;
afterEach(() => {
  if (machineZone === undefined) delete process.env.TZ;
  else process.env.TZ = machineZone;
});

describe("parseScore", () => {
  it.each([
    ["100", 100],
    ["0", 0],
    ["73", 73],
    ["007", 7],
    [" 42 ", 42],
    // A Hindi keyboard's digits.
    ["७५", 75],
    ["१००", 100],
  ])("accepts %j as %d", (typed, score) => {
    expect(parseScore(typed)).toEqual({ score });
  });

  it.each([
    ["", "scoreMissing"],
    ["   ", "scoreMissing"],
    ["101", "scoreRange"],
    ["1000", "scoreRange"],
    ["0100", "scoreRange"],
    ["7.5", "scoreWhole"],
    ["7,5", "scoreWhole"],
    ["-1", "scoreWhole"],
    ["-0", "scoreWhole"],
    ["1e2", "scoreWhole"],
    ["+5", "scoreWhole"],
    ["0x10", "scoreWhole"],
    ["5 0", "scoreWhole"],
    ["Infinity", "scoreWhole"],
    ["٥", "scoreWhole"],
  ])("refuses %j with %s", (typed, problem) => {
    expect(parseScore(typed)).toEqual({ problem });
  });
});

describe("toInstant", () => {
  it("readsTheTimeInTheBrowsersZone", () => {
    // Whatever zone this machine is in, the answer is its own reading of that wall time.
    expect(toInstant("2026-12-20T09:15")).toBe(new Date(2026, 11, 20, 9, 15).toISOString());
  });

  it.each([
    ["Asia/Kolkata", "2026-12-20T09:15", "2026-12-20T03:45:00.000Z"],
    ["UTC", "2026-12-20T09:15", "2026-12-20T09:15:00.000Z"],
    ["America/New_York", "2026-12-20T09:15", "2026-12-20T14:15:00.000Z"],
    // Summer time there: the offset is the one in force on that date.
    ["America/New_York", "2026-07-01T09:15", "2026-07-01T13:15:00.000Z"],
    // Across midnight into the previous day in UTC.
    ["Asia/Kolkata", "2026-12-20T02:00", "2026-12-19T20:30:00.000Z"],
    ["Asia/Kolkata", "2026-12-20T09:15:30", "2026-12-20T03:45:30.000Z"],
  ])("in %s reads %s as %s", (tz, local, instant) => {
    process.env.TZ = tz;
    expect(toInstant(local)).toBe(instant);
  });

  it.each(["", "2026-12-20", "09:15", "2026-12-20T09:15Z", "2026-12-20T09:15+05:30", "2026-13-01T09:15", "2026-02-31T09:15", "garbage"])(
    "refuses %j",
    (local) => {
      expect(toInstant(local)).toBeNull();
    },
  );
});

describe("localMinute", () => {
  it("isTheLocalWallTimeCutToTheMinute", () => {
    process.env.TZ = "Asia/Kolkata";
    expect(localMinute(new Date("2026-12-24T03:45:59.999Z"))).toBe("2026-12-24T09:15");
    expect(localMinute(new Date("2026-01-04T18:35:00Z"))).toBe("2026-01-05T00:05");
  });

  it("neverLiesAheadOfNow", () => {
    const now = new Date();
    expect(new Date(toInstant(localMinute(now))!).getTime()).toBeLessThanOrEqual(now.getTime());
  });
});

describe("checkPracticalTest", () => {
  beforeEach(() => {
    process.env.TZ = "Asia/Kolkata";
  });
  const now = new Date("2026-12-24T06:00:00Z");
  const valid: PracticalFields = {
    workerProfileId: "12",
    taskId: "34",
    listId: "5",
    score: "73",
    conductedAt: "2026-12-24T09:15",
    notes: "  wire joined well  ",
  };

  it("buildsTheRequest", () => {
    expect(checkPracticalTest(valid, now)).toEqual({
      request: {
        workerProfileId: 12,
        taskId: 34,
        listId: 5,
        score: 73,
        conductedAt: "2026-12-24T03:45:00.000Z",
        notes: "wire joined well",
      },
    });
  });

  it("sendsBlankNotesAsNull", () => {
    const result = checkPracticalTest({ ...valid, notes: "   \n " }, now);
    expect("request" in result && result.request.notes).toBeNull();
  });

  it("listsEveryProblem", () => {
    expect(
      checkPracticalTest({ workerProfileId: "", taskId: "", listId: "", score: "7.5", conductedAt: "", notes: "" }, now),
    ).toEqual({
      problems: ["worker", "task", "scoreWhole", "when"],
    });
  });

  // The task select offers only tasks on a current list, so a task without one is no choice.
  it("refusesATaskWithNoList", () => {
    expect(checkPracticalTest({ ...valid, listId: "" }, now)).toEqual({ problems: ["task"] });
  });

  it("refusesATimeAheadOfNow", () => {
    const ahead = new Date(now.getTime() + 60_000);
    const local = localMinute(ahead);
    expect(checkPracticalTest({ ...valid, conductedAt: local }, now)).toEqual({ problems: ["future"] });
    // Now itself is fine.
    expect("request" in checkPracticalTest({ ...valid, conductedAt: localMinute(now) }, now)).toBe(true);
  });

  it("allowsAThousandCharactersOfNotes", () => {
    const thousand = "अ".repeat(1000);
    expect("request" in checkPracticalTest({ ...valid, notes: ` ${thousand} ` }, now)).toBe(true);
    expect(checkPracticalTest({ ...valid, notes: thousand + "ब" }, now)).toEqual({ problems: ["notesLong"] });
  });
});

describe("practicalProblemsFrom", () => {
  const error = (status: number, body: unknown) => new ApiError(status, body);

  it.each([
    [error(400, { message: "conductedAt cannot be in the future" }), ["future"]],
    [error(400, { message: "Unknown worker" }), ["unknownWorker"]],
    [error(400, { message: "Unknown task" }), ["unknownTask"]],
    [error(400, { message: "Malformed request body" }), ["invalid"]],
    [error(400, { fieldErrors: { score: "must be less than or equal to 100" } }), ["scoreRange"]],
    [error(400, { fieldErrors: { notes: "size", workerProfileId: "null" } }), ["notesLong", "worker"]],
    [error(400, { fieldErrors: { taskId: "null", conductedAt: "null", other: "x" } }), ["task", "when", "invalid"]],
    // The session is gone: nothing was saved, and saying "maybe" would let the mark be abandoned.
    [error(401, null), ["loginAgain"]],
    [error(401, { message: "Invalid token" }), ["loginAgain"]],
    [error(403, { message: "Forbidden" }), ["forbidden"]],
    [error(404, null), ["notFound"]],
    [error(409, { message: "Worker has no active consent" }), ["noConsent"]],
    // The list changed after the page loaded it.
    [error(409, { message: "Practical test list changed (version 2 is current): reload" }), ["listChanged"]],
    [error(409, { message: "Practical test list is for another trade: reload" }), ["listChanged"]],
    [error(409, { message: "Task is not on the practical test list: reload" }), ["listChanged"]],
    [error(409, { message: "Practical test list is not frozen: a trade is tested only on a frozen list" }), ["listChanged"]],
    [error(400, { message: "Unknown practical test list" }), ["listChanged"]],
    [error(409, { message: "conductedAt is before the practical test list was frozen" }), ["beforeList"]],
    [error(400, { fieldErrors: { listId: "must not be null" } }), ["listChanged"]],
    [error(409, { message: "Something else" }), ["conflict"]],
    [error(500, null), ["unsure"]],
    [error(503, null), ["unsure"]],
    [new TypeError("Failed to fetch"), ["unsure"]],
    [new DOMException("The operation was aborted.", "AbortError"), ["unsure"]],
  ])("maps %o", (e, problems) => {
    expect(practicalProblemsFrom(e)).toEqual(problems);
  });
});

describe("newestFirst", () => {
  const test = (id: number, conductedAt: string): PracticalTestDto => ({
    id,
    workerProfileId: 1,
    taskId: 1,
    listId: 1,
    assessorUserId: 1,
    score: 50,
    conductedAt,
    notes: null,
    createdAt: conductedAt,
  });

  it("putsTheLatestTestFirstAndBreaksTiesByTheLaterRecord", () => {
    const tests = [
      test(1, "2026-12-01T10:00:00Z"),
      test(2, "2026-12-20T10:00:00Z"),
      test(3, "2026-12-01T10:00:00Z"),
      test(4, "2026-12-10T10:00:00.5Z"),
    ];
    expect(newestFirst(tests).map((each) => each.id)).toEqual([2, 4, 3, 1]);
    // The server's list is left as it was.
    expect(tests.map((each) => each.id)).toEqual([1, 2, 3, 4]);
  });
});
