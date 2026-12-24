import { describe, expect, it } from "vitest";
import { normalizePhone, PHONE } from "./phone";

describe("normalizePhone", () => {
  it("keepsTenDigits", () => expect(normalizePhone(" 9876543210 ")).toBe("9876543210"));
  it("dropsTheCountryCodeAndSpacing", () => {
    for (const typed of ["+91 98765 43210", "+91-9876543210", "919876543210", "09876543210"]) {
      expect(normalizePhone(typed), typed).toBe("9876543210");
    }
  });
  it("keepsATenDigitNumberThatStartsWith91", () => expect(normalizePhone("9198765432")).toBe("9198765432"));
  it("leavesAWrongNumberWrong", () => {
    for (const typed of ["12345", "98765432101", "+4498765432", "abcdefghij"]) {
      expect(PHONE.test(normalizePhone(typed)), typed).toBe(false);
    }
  });
});
