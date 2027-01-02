import { describe, expect, it } from "vitest";
import { registrationEnabled } from "./registrationEnabled";

describe("registrationEnabled", () => {
  it("isOnOnlyForExactlyTrue", () => {
    expect(registrationEnabled("true")).toBe(true);
    for (const value of [undefined, "", "false", "TRUE", "1", " true"]) {
      expect(registrationEnabled(value), String(value)).toBe(false);
    }
  });
});
