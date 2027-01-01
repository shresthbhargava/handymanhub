import { describe, expect, it } from "vitest";
import { verifyPassport } from "@/lib/passport/verify";
import {
  buildExampleToken,
  EXAMPLE_DEFAULT_COUNTS,
  EXAMPLE_NOW_MS,
  EXAMPLE_PASSPORT_KEY,
} from "./examplePassport";

describe("examplePassport", () => {
  it("verifiesUntouchedExampleAsGenuine", async () => {
    const token = buildExampleToken(
      EXAMPLE_DEFAULT_COUNTS.houseWiring,
      EXAMPLE_DEFAULT_COUNTS.plumbing,
    );
    const result = await verifyPassport(token, [EXAMPLE_PASSPORT_KEY], EXAMPLE_NOW_MS);
    expect(result.verdict).toBe("genuine");
  });

  it("detectsTamperedCountAsNotGenuine", async () => {
    const tampered = buildExampleToken(
      EXAMPLE_DEFAULT_COUNTS.houseWiring + 1,
      EXAMPLE_DEFAULT_COUNTS.plumbing,
    );
    const result = await verifyPassport(tampered, [EXAMPLE_PASSPORT_KEY], EXAMPLE_NOW_MS);
    expect(result.verdict).toBe("not_genuine");
  });
});

