import { describe, expect, it } from "vitest";
import { estimate, rupees } from "./money";

describe("rupees", () => {
  it("groupsTheIndianWayWithNoPaiseUnlessThereAreSome", () => {
    expect(rupees(700, "en")).toBe("₹700");
    expect(rupees(140000, "en")).toBe("₹1,40,000");
    expect(rupees("1950.00", "en")).toBe("₹1,950");
    expect(rupees(750.5, "en")).toBe("₹750.50");
    // Hindi keeps the same digits.
    expect(rupees(1400, "hi")).toBe("₹1,400");
  });
});

describe("estimate", () => {
  it("isTheRateTimesTheDaysInPaise", () => {
    expect(estimate(700, 2)).toBe(1400);
    expect(estimate("650.00", 3)).toBe(1950);
    expect(estimate(0.1, 3)).toBe(0.3);
    expect(estimate("750.50", 2)).toBe(1501);
  });

  it("isNullWithoutARateOrValidDays", () => {
    for (const rate of [null, undefined, ""]) expect(estimate(rate, 2)).toBeNull();
    for (const days of [0, -1, 1.5, 366, Number.NaN]) expect(estimate(700, days)).toBeNull();
  });
});
