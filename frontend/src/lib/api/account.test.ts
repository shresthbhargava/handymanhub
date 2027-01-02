import { describe, expect, it, vi } from "vitest";
import { accountApi, adminProblemsApi, failureOf, isAddressText, isLabel, isName, isPinCode, isProblemText } from "./account";
import type { ApiClient } from "./client";
import { ApiError } from "./errors";

describe("the account checks, as the server makes them", () => {
  it("checksEachFieldOnceTrimmed", () => {
    expect([isName(" A "), isName("Jo"), isName("x".repeat(100)), isName("x".repeat(101))]).toEqual([
      false,
      true,
      true,
      false,
    ]);
    expect([isLabel("  "), isLabel("घर"), isLabel("x".repeat(41))]).toEqual([false, true, false]);
    expect([isAddressText("abcd"), isAddressText(" 12 Road "), isAddressText("x".repeat(301))]).toEqual([
      false,
      true,
      false,
    ]);
    expect(["462016", " 462016 ", "062016", "46201", "4620166", "46201a"].map(isPinCode)).toEqual([
      true,
      true,
      false,
      false,
      false,
      false,
    ]);
    expect([isProblemText("short"), isProblemText("x".repeat(10)), isProblemText("x".repeat(1001))]).toEqual([
      false,
      true,
      false,
    ]);
  });

  it("namesEachFailure", () => {
    expect(failureOf(new TypeError("Failed to fetch"))).toBe("offline");
    expect(failureOf(new ApiError(429, null))).toBe("tooMany");
    expect(failureOf(new ApiError(400, null))).toBe("invalid");
    expect(failureOf(new ApiError(409, null))).toBe("conflict");
    expect(failureOf(new ApiError(500, null))).toBe("failed");
  });
});

describe("the account api", () => {
  it("sendsOnlyAsThisUser", async () => {
    const request = vi.fn(async () => undefined);
    const api = { request } as unknown as ApiClient;
    await accountApi(api, 9).changePassword("old", "new-password", "r1");
    await accountApi(api, 9).deleteAddress(3);
    await adminProblemsApi(api, 1).list(null);
    await adminProblemsApi(api, 1).list("OPEN");
    expect(request.mock.calls).toEqual([
      [
        "POST",
        "/api/v1/me/account/password",
        { currentPassword: "old", newPassword: "new-password", refreshToken: "r1" },
        { asUser: 9, timeoutMs: 30_000 },
      ],
      ["DELETE", "/api/v1/me/addresses/3", undefined, { asUser: 9, timeoutMs: 30_000 }],
      ["GET", "/api/v1/admin/problems", undefined, { asUser: 1, timeoutMs: 30_000 }],
      ["GET", "/api/v1/admin/problems?status=OPEN", undefined, { asUser: 1, timeoutMs: 30_000 }],
    ]);
  });
});
