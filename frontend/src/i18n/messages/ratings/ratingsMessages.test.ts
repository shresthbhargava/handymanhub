import { describe, expect, it } from "vitest";
import en from "./en.json";
import hi from "./hi.json";
import linkEn from "./link/en.json";
import linkHi from "./link/hi.json";

const EMOJI = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{2300}-\u{23FF}\u{FE0F}]/u;

function leaves(node: object, prefix = ""): [string, unknown][] {
  return Object.entries(node).flatMap(([key, value]) =>
    typeof value === "object" && value !== null
      ? leaves(value, `${prefix}${key}.`)
      : [[prefix + key, value] as [string, unknown]],
  );
}

const keys = (messages: object) => leaves(messages).map(([key]) => key).sort();
const slots = (text: unknown) => [...String(text).matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort();

describe("ratings messages", () => {
  for (const [name, a, b] of [
    ["ratings", hi, en],
    ["ratings link", linkHi, linkEn],
  ] as const) {
    it(`${name}: hi and en have matching keys and the same {slots}`, () => {
      expect(keys(a)).toEqual(keys(b));
      const other = Object.fromEntries(leaves(b));
      for (const [key, value] of leaves(a)) expect(slots(value), key).toEqual(slots(other[key]));
    });

    it(`${name}: no empty strings or emoji`, () => {
      for (const [key, value] of [...leaves(a), ...leaves(b)]) {
        expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
        expect(EMOJI.test(String(value)), key).toBe(false);
      }
    });
  }

  it("namesThePartsAsTheOwnerDid", () => {
    expect(hi.parts).toEqual({
      punctuality: "समय पर",
      workQuality: "काम की गुणवत्ता",
      behaviour: "व्यवहार",
      cleanliness: "सफ़ाई",
    });
  });

  it("saysTheTwoGradesAreSeparate", () => {
    expect(en.feedback.note).toBe("Customer ratings are separate from your mentor-verified skills.");
    expect(en.profile.mentorTitle).toBe("Skill verified by mentors");
    expect(en.profile.customerTitle).toBe("Customer rating");
  });
});
