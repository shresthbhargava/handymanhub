import { describe, expect, it } from "vitest";
import { marketplaceEnabled } from "./marketplaceEnabled";

describe("marketplaceEnabled", () => {
  it("isOnOnlyForExactlyTrue", () => {
    expect(marketplaceEnabled("true")).toBe(true);
    for (const value of [undefined, "", "false", "TRUE", "1", " true"]) {
      expect(marketplaceEnabled(value), String(value)).toBe(false);
    }
  });
});
