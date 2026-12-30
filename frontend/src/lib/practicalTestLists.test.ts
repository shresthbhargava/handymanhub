import { describe, expect, it } from "vitest";
import { ApiError } from "./api/errors";
import type { PracticalTestListDto } from "./api/types";
import {
  currentOf,
  draftOf,
  freezeNeedsConfirm,
  freezeRequest,
  listProblemsFrom,
  nextVersion,
  REASON_MAX,
  tasksChanged,
} from "./practicalTestLists";

const list = (overrides: Partial<PracticalTestListDto> = {}): PracticalTestListDto => ({
  id: 1,
  tradeId: 7,
  tradeCode: "ELECTRICIAN",
  version: 1,
  createdAt: "2026-12-30T10:00:00Z",
  createdBy: 3,
  frozenAt: "2026-12-30T11:00:00Z",
  frozenBy: 3,
  current: true,
  testCount: 0,
  taskCodesSha256: "ab".repeat(32),
  missingSafetyCritical: [],
  tasks: [{ taskId: 11, code: "ELEC_A", nameEn: "A", nameHi: "ए", difficulty: 1, safetyCritical: false }],
  ...overrides,
});

const draft = (overrides: Partial<PracticalTestListDto> = {}) =>
  list({ id: 2, version: 2, frozenAt: null, frozenBy: null, current: false, ...overrides });

describe("currentOf, draftOf and nextVersion", () => {
  it("findTheCurrentListAndTheDraft", () => {
    const old = list({ id: 0, version: 1, current: false });
    const current = list({ id: 1, version: 2 });
    const next = draft({ id: 2, version: 3 });
    expect(currentOf([next, current, old])).toBe(current);
    expect(draftOf([next, current, old])).toBe(next);
    expect(nextVersion([next, current, old])).toBe(4);
  });

  it("findNothingForATradeWithNoList", () => {
    expect(currentOf([])).toBeNull();
    expect(draftOf([])).toBeNull();
    expect(nextVersion([])).toBe(1);
    // A first draft is not current.
    expect(currentOf([draft({ version: 1 })])).toBeNull();
  });
});

describe("freezeNeedsConfirm", () => {
  it("onlyWhenTestsAreRecordedUnderTheCurrentList", () => {
    expect(freezeNeedsConfirm([])).toBe(false);
    expect(freezeNeedsConfirm([draft({ version: 1 })])).toBe(false);
    expect(freezeNeedsConfirm([draft(), list({ testCount: 0 })])).toBe(false);
    expect(freezeNeedsConfirm([draft(), list({ testCount: 3 })])).toBe(true);
    // Tests under an older version end no cohort now.
    expect(freezeNeedsConfirm([draft({ version: 3 }), list({ version: 2 }), list({ version: 1, current: false, testCount: 9 })])).toBe(false);
  });
});

describe("freezeRequest", () => {
  it("sendsNothingExtraWhenNoCohortEnds", () => {
    expect(freezeRequest(false, false, "")).toEqual({ body: {} });
  });

  it("needsTheBoxAndAReasonWhenACohortEnds", () => {
    expect(freezeRequest(true, false, "")).toEqual({ problems: ["confirm", "reason"] });
    expect(freezeRequest(true, true, "   ")).toEqual({ problems: ["reason"] });
    expect(freezeRequest(true, false, "New tasks")).toEqual({ problems: ["confirm"] });
    expect(freezeRequest(true, true, "x".repeat(REASON_MAX + 1))).toEqual({ problems: ["reason"] });
    expect(freezeRequest(true, true, "  New tasks  ")).toEqual({ body: { confirm: true, reason: "New tasks" } });
  });
});

describe("tasksChanged", () => {
  it("comparesTheTickedTasksWithTheSavedOnes", () => {
    const saved = draft();
    expect(tasksChanged(saved, new Set([11]))).toBe(false);
    expect(tasksChanged(saved, new Set())).toBe(true);
    expect(tasksChanged(saved, new Set([12]))).toBe(true);
    expect(tasksChanged(saved, new Set([11, 12]))).toBe(true);
  });
});

describe("listProblemsFrom", () => {
  const refused = (status: number, message: string) => new ApiError(status, { message });

  it.each([
    [409, "Trade ELEC already has a draft practical test list (version 2): edit or freeze it", "draftExists"],
    [409, "Practical test list version 1 is frozen and cannot change: make a new version", "frozen"],
    [409, "Practical test list version 1 is already frozen", "frozen"],
    [409, "An empty practical test list cannot be frozen", "empty"],
    [409, "The list has a task that is not in trade ELEC", "otherTrade"],
    [400, "Task ELEC_X is not in the list's trade", "otherTrade"],
    [
      409,
      "3 practical tests are recorded under version 1: freezing version 2 ends that cohort. Send confirm=true and a reason",
      "needsConfirm",
    ],
    [409, "Something else", "conflict"],
    [400, "Unknown trade", "invalid"],
  ])("maps %d %j", (status, message, problem) => {
    expect(listProblemsFrom(refused(status, message))).toEqual([problem]);
  });

  it("mapsTheRest", () => {
    expect(listProblemsFrom(new ApiError(403, null))).toEqual(["forbidden"]);
    expect(listProblemsFrom(new ApiError(404, { message: "Practical test list not found" }))).toEqual(["notFound"]);
    expect(listProblemsFrom(new ApiError(500, null))).toEqual(["network"]);
    expect(listProblemsFrom(new TypeError("Failed to fetch"))).toEqual(["network"]);
  });
});
