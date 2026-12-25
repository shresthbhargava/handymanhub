import { describe, expect, it } from "vitest";
import { ApiError } from "./api/errors";
import type { QueueItemDto } from "./api/types";
import {
  needsComment,
  needsRating,
  clearNotice,
  setNotice,
  takeNotice,
  parseRubric,
  problemsOf,
  requestOf,
  returnNotice,
  sendProblem,
  sortByDue,
  type ReviewDraft,
} from "./review";

const draft = (extra: Partial<ReviewDraft>): ReviewDraft => ({
  decision: "APPROVED",
  rating: 4,
  confidence: 3,
  comment: "",
  checks: {},
  ...extra,
});

const RUBRIC = [
  { id: "r1", textEn: "A", textHi: "अ" },
  { id: "r2", textEn: "B", textHi: "ब" },
];

describe("what each decision requires", () => {
  it("ratingOnlyForApproveAndCommentOnlyForTheOthers", () => {
    expect(["APPROVED", "REJECTED", "NEEDS_MORE"].map((d) => [needsRating(d as never), needsComment(d as never)])).toEqual(
      [
        [true, false],
        [false, true],
        [false, true],
      ],
    );
  });

  it("namesEverythingMissing", () => {
    expect(problemsOf(draft({ decision: null, rating: null, confidence: null }))).toEqual(["decision", "confidence"]);
    expect(problemsOf(draft({ rating: null }))).toEqual(["rating"]);
    expect(problemsOf(draft({ decision: "REJECTED", rating: null }))).toEqual(["commentRequired"]);
    expect(problemsOf(draft({ decision: "NEEDS_MORE", comment: " \n " }))).toEqual(["commentRequired"]);
    expect(problemsOf(draft({}))).toEqual([]);
  });

  it("limitsTheTrimmedCommentTo1000", () => {
    const at = (length: number) => problemsOf(draft({ comment: `  ${"क".repeat(length)}  ` }));
    expect(at(1000)).toEqual([]);
    expect(at(1001)).toEqual(["commentTooLong"]);
  });
});

describe("requestOf", () => {
  it("sendsEveryRubricItemAsTrueOrFalse", () => {
    expect(requestOf(draft({ checks: { r2: true } }), RUBRIC)).toEqual({
      decision: "APPROVED",
      rating: 4,
      confidence: 3,
      rubricScores: { r1: false, r2: true },
    });
  });

  it("leavesOutTheRatingUnlessApprovingAndTrimsTheComment", () => {
    expect(requestOf(draft({ decision: "REJECTED", rating: 5, comment: " no " }), [])).toEqual({
      decision: "REJECTED",
      confidence: 3,
      comment: "no",
    });
  });
});

describe("parseRubric", () => {
  it("readsTheItemsAndToleratesNothingUsable", () => {
    expect(parseRubric(JSON.stringify(RUBRIC))).toEqual(RUBRIC);
    for (const bad of [null, "", "not json", "{}", "[1]", "[null]"]) expect(parseRubric(bad)).toEqual([]);
  });

  it("readsAWholeNumberIdAsText", () => {
    // The server allows integer ids, and keys rubricScores by their text.
    const json = '[{"id":1,"textEn":"a","textHi":"अ"},{"id":1.5,"textEn":"b","textHi":"ब"}]';
    expect(parseRubric(json)).toEqual([{ id: "1", textEn: "a", textHi: "अ" }]);
  });
});

describe("sortByDue", () => {
  it("putsTheSoonestFirst", () => {
    const item = (dueAt: string) => ({ dueAt }) as QueueItemDto;
    const items = [item("2026-01-02T00:00:00Z"), item("2026-01-01T10:00:00Z"), item("2026-01-01T09:00:00.500Z")];
    expect(sortByDue(items).map((i) => i.dueAt)).toEqual([
      "2026-01-01T09:00:00.500Z",
      "2026-01-01T10:00:00Z",
      "2026-01-02T00:00:00Z",
    ]);
  });
});

describe("what a refusal says", () => {
  const error = (status: number, message?: string) => new ApiError(status, { message });

  it("sendsBackToTheQueueOn409And403Only", () => {
    expect(returnNotice(error(409, "Evidence was withdrawn"))).toBe("withdrawn");
    expect(returnNotice(error(409, "Already assessed; send supersedesId to revise"))).toBe("alreadyAssessed");
    expect(returnNotice(error(403, "You are not assigned to this evidence"))).toBe("notAssigned");
    expect(returnNotice(error(403, "You cannot assess evidence you captured"))).toBe("ownCapture");
    expect(returnNotice(error(403, "Something new"))).toBe("refused");
    expect(returnNotice(error(400))).toBeNull();
    expect(returnNotice(new TypeError("offline"))).toBeNull();
  });

  it("neverPassesTheServersEnglishOn", () => {
    expect(sendProblem(error(400, "comment is required for REJECTED"))).toBe("commentRequired");
    expect(sendProblem(new ApiError(400, { fieldErrors: { comment: "size must be…" } }))).toBe("commentTooLong");
    expect(sendProblem(error(400, "rating is required for APPROVED"))).toBe("rating");
    expect(sendProblem(error(400, "rubricScores is too large"))).toBe("rejected");
    expect(sendProblem(error(500, "boom"))).toBe("network");
    expect(sendProblem(new TypeError("offline"))).toBe("network");
  });
});

describe("the queue's notice", () => {
  it("isOnlyForTheMentorItWasSetForAndShownOnce", () => {
    setNotice(1, "withdrawn");
    expect(takeNotice(2)).toBeNull();
    expect(takeNotice(1)).toBe("withdrawn");
    expect(takeNotice(1)).toBeNull();
    setNotice(1, "sent");
    clearNotice();
    expect(takeNotice(1)).toBeNull();
  });
});
