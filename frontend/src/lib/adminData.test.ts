// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "./api/errors";
import type { AssessmentBacklogDto } from "./api/types";
import {
  ageInDays,
  correctedRating,
  decimals,
  exportFileName,
  exportPath,
  exportProblem,
  mentorName,
  overdueFirst,
  hoursText,
  REPORT_DAYS,
  reportFileName,
  RUNBOOK_UNASSIGNED,
  saveBlob,
} from "./adminData";

type Open = AssessmentBacklogDto["open"][number];
const item = (evidenceId: string, dueAt: string, overdue: boolean): Open => ({
  evidenceId,
  mentorProfileId: 1,
  reason: "PRIMARY",
  dueAt,
  overdue,
});

describe("backlog", () => {
  it("overdueFirstGoesByTheFlagThenTheDueTime", () => {
    const items = [
      item("a", "2026-01-01T00:00:00Z", false),
      item("b", "2026-01-03T00:00:00Z", true),
      item("c", "2026-01-02T00:00:00Z", false),
      item("d", "2026-01-02T00:00:00Z", true),
      item("e", "2026-01-01T00:00:00Z", false),
    ];
    expect(overdueFirst(items).map((i) => i.evidenceId)).toEqual(["d", "b", "a", "e", "c"]);
    expect(items[0].evidenceId).toBe("a");
  });

  it("anUnknownMentorIsShownByTheirId", () => {
    const mentors = [{ mentorProfileId: 4, userId: 9, name: "Ravi", tradeId: 1 }];
    expect(mentorName(mentors, 4)).toBe("Ravi");
    expect(mentorName(mentors, 77)).toBe("77");
  });

  it("linksTheRunbooksStableAnchor", () => {
    expect(RUNBOOK_UNASSIGNED).toMatch(/\/docs\/runbook\.md#unassigned-evidence$/);
  });
});

describe("exports", () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it("namesTheFileWithTheLocalDate", () => {
    expect(exportFileName("competency", new Date(2026, 0, 5, 23, 59))).toBe("hunarsetu-competency-2026-01-05.csv");
    expect(exportFileName("ratings", new Date(2026, 11, 24, 0, 1))).toBe("hunarsetu-ratings-2026-12-24.csv");
    expect(exportFileName("bias-model", new Date(2026, 11, 30, 9, 0))).toBe("hunarsetu-bias-model-2026-12-30.csv");
  });

  it("fetchesEachKindFromItsServerFile", () => {
    expect(exportPath("competency")).toBe("/api/v1/pilot/export/competency.csv");
    expect(exportPath("ratings")).toBe("/api/v1/pilot/export/ratings.csv");
    expect(exportPath("bias-model")).toBe("/api/v1/pilot/export/bias_model.csv");
  });

  it("saveBlobClicksALinkThenRevokesItsUrl", () => {
    vi.useFakeTimers();
    const create = vi.fn(() => "blob:test/1");
    const revoke = vi.fn();
    Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke });
    const clicked: { href: string; download: string; attached: boolean }[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push({ href: this.href, download: this.download, attached: this.isConnected });
    });
    const blob = new Blob(["a,b\r\n"], { type: "text/csv" });

    saveBlob(blob, "hunarsetu-ratings-2026-12-24.csv");

    expect(create).toHaveBeenCalledWith(blob);
    expect(clicked).toEqual([{ href: "blob:test/1", download: "hunarsetu-ratings-2026-12-24.csv", attached: true }]);
    expect(document.querySelector("a")).toBeNull();
    vi.runAllTimers();
    expect(revoke).toHaveBeenCalledWith("blob:test/1");
  });

  it("onlyTheServersMissingKeyAnswerMeansNotConfigured", () => {
    expect(exportProblem(new ApiError(503, { message: "PILOT_EXPORT_KEY is not configured" }))).toBe(
      "exportNotConfigured",
    );
    // Another 503 (a gateway, a restart) is not about the key.
    expect(exportProblem(new ApiError(503, { message: "Could not delete media; retry" }))).toBe("exportUnavailable");
    expect(exportProblem(new ApiError(503, "<html>Service Unavailable</html>"))).toBe("exportUnavailable");
    expect(exportProblem(new ApiError(503, null))).toBe("exportUnavailable");
    expect(exportProblem(new ApiError(403, null))).toBe("forbidden");
    expect(exportProblem(new TypeError("Failed to fetch"))).toBe("network");
    expect(exportProblem(new ApiError(500, null))).toBe("network");
  });
});

describe("competency numbers", () => {
  it("formatsAsTheTableNeeds", () => {
    expect(decimals(0.6363636, 3)).toBe("0.636");
    expect(decimals(1, 2)).toBe("1.00");
    expect(decimals(2.4, 3)).toBe("2.400");
    expect(ageInDays(0.0001)).toBe("0");
    expect(ageInDays(41.97)).toBe("41");
    expect(ageInDays(-0.001)).toBe("0");
  });
});

describe("bias-corrected ratings", () => {
  it("showsTheRawRatingInBracketsOnlyWhenItDiffers", () => {
    expect(correctedRating(0.85715, 1)).toBe("0.857 (1.000)");
    expect(correctedRating(0.75, 0.75)).toBe("0.750");
    // Equal as shown: no brackets for a difference the table cannot show.
    expect(correctedRating(0.7500001, 0.75)).toBe("0.750");
    // A worker's view, or an older server: no raw rating at all.
    expect(correctedRating(0.6, undefined)).toBe("0.600");
    expect(correctedRating(0, 0.125)).toBe("0.000 (0.125)");
  });
});

describe("ops report", () => {
  it("offersSevenFourteenAndThirtyDays", () => {
    expect(REPORT_DAYS).toEqual([7, 14, 30]);
  });

  it("namesTheCsvWithTheDaysAndTheLocalDate", () => {
    expect(reportFileName(14, new Date(2026, 11, 29, 23, 59))).toBe("hunarsetu-ops-report-14d-2026-12-29.csv");
  });

  it("showsHoursToOneDecimalAndNoMedianAsNull", () => {
    expect(hoursText(3.5)).toBe("3.5");
    expect(hoursText(4)).toBe("4.0");
    expect(hoursText(0.04)).toBe("0.0");
    expect(hoursText(null)).toBeNull();
  });
});
