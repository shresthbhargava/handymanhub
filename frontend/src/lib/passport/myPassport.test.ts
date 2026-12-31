import { describe, expect, it, vi } from "vitest";
import type { ApiClient } from "../api/client";
import { ApiError } from "../api/errors";
import { failureOf, issuePassport, passportNames, passportStatus, revokePassports } from "./myPassport";

/** An API client whose every request answers with `answer`. */
const answering = (answer: () => Promise<unknown>) =>
  ({ request: vi.fn(answer) }) as unknown as Pick<ApiClient, "request"> & { request: ReturnType<typeof vi.fn> };

const issued = { token: "h.p.s", pid: "AAECAwQFBgcICQoLDA0ODw", expiresAt: "2027-03-30T00:00:00Z" };

describe("failureOf", () => {
  it("namesEachAnswerTheIssueEndpointGives", () => {
    expect(failureOf(new ApiError(409, null))).toBe("no_trades");
    expect(failureOf(new ApiError(403, null))).toBe("no_consent");
    expect(failureOf(new ApiError(503, null))).toBe("no_keys");
    expect(failureOf(new ApiError(404, null))).toBe("not_available");
    expect(failureOf(new TypeError("Failed to fetch"))).toBe("network");
    expect(failureOf(new ApiError(500, null))).toBe("failed");
    // PassportName refuses the name: only the pilot team can correct it.
    expect(failureOf(new ApiError(400, null))).toBe("name");
  });
});

describe("failureOf on the consent version", () => {
  it("tellsAConsentThatDoesNotCoverPassportsFromNoCountedWork", () => {
    expect(failureOf(new ApiError(409, { message: "consentDoesNotCoverPassports" }))).toBe("consent_not_covered");
    expect(failureOf(new ApiError(409, { message: "No trade has assessed work to show yet" }))).toBe("no_trades");
  });
});

describe("issuePassport", () => {
  it("asksAsThisUserForTheNameFormChosen", async () => {
    const api = answering(async () => issued);

    expect(await issuePassport(api, 7, "FIRST")).toEqual(issued);
    expect(api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport", { name: "FIRST" }, {
      asUser: 7,
      timeoutMs: 30_000,
    });
  });

  it("refusesAnAnswerThatIsNotAPassport", async () => {
    const api = answering(async () => ({ token: 3 }));

    await expect(issuePassport(api, 7, "FULL")).rejects.toThrow();
  });
});

describe("revokePassports", () => {
  it("asksAsThisUser", async () => {
    const api = answering(async () => undefined);

    await revokePassports(api, 7);

    expect(api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport/revoke", undefined, {
      asUser: 7,
      timeoutMs: 30_000,
    });
  });
});

describe("passportStatus", () => {
  it("asksThePublicStatusWithThePidOnly", async () => {
    const api = answering(async () => ({ status: "not_current" }));

    expect(await passportStatus(api, issued.pid)).toBe("not_current");
    expect(api.request).toHaveBeenCalledWith("POST", "/api/v1/passport/status", { pid: issued.pid }, {
      auth: false,
      timeoutMs: 10_000,
    });
  });

  it("isUnknownWithoutAClearAnswer", async () => {
    expect(await passportStatus(answering(async () => ({ status: "maybe" })), "p")).toBeNull();
    expect(await passportStatus(answering(async () => Promise.reject(new TypeError("offline"))), "p")).toBeNull();
    expect(await passportStatus(answering(async () => ({ status: "current" })), "p")).toBe("current");
  });
});

// As the backend's PassportName: NFC, words split on spaces, at most 30 code points.
describe("passportNames", () => {
  it("joinsTheWordsWithOneSpaceAndTakesTheFirstWord", () => {
    expect(passportNames("  Asha\u00a0  Devi ")).toEqual({ full: "Asha Devi", first: "Asha", fullFits: true });
  });

  it("countsCodePointsAfterNfcAsTheServerDoes", () => {
    // 33 code points.
    expect(passportNames("Rameshwar Prasad Vishwakarma Raju").fullFits).toBe(false);
    expect(passportNames("a".repeat(30)).fullFits).toBe(true);
    expect(passportNames("a".repeat(31)).fullFits).toBe(false);
    // One code point each, two UTF-16 units: 30 fit.
    expect(passportNames("𝐀".repeat(30)).fullFits).toBe(true);
    // "é" decomposed is two code points, one after NFC.
    expect(passportNames("e\u0301".repeat(30)).fullFits).toBe(true);
    // Devanagari marks are code points of their own: "सुनीता " is 7.
    expect(passportNames("सुनीता ".repeat(4) + "सुन").fullFits).toBe(false);
    expect(passportNames("सुनीता ".repeat(4) + "सु").fullFits).toBe(true);
  });
});
