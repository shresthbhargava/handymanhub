import { describe, expect, it } from "vitest";
import en from "./messages/en.json";
import hi from "./messages/hi.json";

function leaves(node: object, prefix = ""): [string, unknown][] {
  return Object.entries(node).flatMap(([key, value]) =>
    typeof value === "object" && value !== null
      ? leaves(value, `${prefix}${key}.`)
      : [[prefix + key, value] as [string, unknown]],
  );
}

const keys = (messages: object) => leaves(messages).map(([key]) => key).sort();

describe("messages", () => {
  it("hiAndEnHaveTheSameKeys", () => {
    expect(keys(hi)).toEqual(keys(en));
  });

  it("noEmptyStrings", () => {
    for (const [key, value] of [...leaves(hi), ...leaves(en)]) {
      expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
    }
  });

  it("experimentalLabelIsVerbatim", () => {
    expect(hi.score.experimental).toBe("प्रयोगात्मक — यह प्रमाणपत्र नहीं है");
    expect(en.score.experimental).toBe("Experimental — not a certification");
  });
});
