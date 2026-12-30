import { describe, expect, it, vi } from "vitest";
import type { ApiClient } from "../api/client";
import { ApiError } from "../api/errors";
import { failureOf, issuePassport, passportStatus, revokePassports } from "./myPassport";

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
    expect(failureOf(new ApiError(400, null))).toBe("failed");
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
