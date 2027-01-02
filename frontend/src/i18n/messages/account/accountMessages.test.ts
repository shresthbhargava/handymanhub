import { describe, expect, it } from "vitest";
import { PROBLEM_CATEGORIES, PROBLEM_STATUSES } from "@/lib/api/account";
import en from "./en.json";
import hi from "./hi.json";

const EMOJI = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{2300}-\u{23FF}\u{FE0F}]/u;

function leaves(node: object, prefix = ""): [string, unknown][] {
  return Object.entries(node).flatMap(([key, value]) =>
    typeof value === "object" && value !== null
      ? leaves(value, `${prefix}${key}.`)
      : [[prefix + key, value] as [string, unknown]],
  );
}

const keys = (messages: object) => leaves(messages).map(([key]) => key).sort();
const slots = (text: unknown) => (String(text).match(/\{\w+\}/g) ?? []).sort();

describe("account messages", () => {
  it("hiAndEnHaveMatchingKeys", () => {
    expect(keys(hi)).toEqual(keys(en));
  });

  it("noEmptyStringsOrEmoji", () => {
    for (const [key, value] of [...leaves(hi), ...leaves(en)]) {
      expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
      expect(EMOJI.test(String(value)), key).toBe(false);
    }
  });

  it("eachStringHasTheSameSlotsInBothLanguages", () => {
    const english = Object.fromEntries(leaves(en));
    for (const [key, value] of leaves(hi)) expect(slots(value), key).toEqual(slots(english[key]));
  });

  it("namesEveryCategoryAndStatusTheServerKnows", () => {
    for (const messages of [hi, en]) {
      for (const category of PROBLEM_CATEGORIES) expect(messages.report.categories[category], category).toBeTruthy();
      for (const status of PROBLEM_STATUSES) expect(messages.report.status[status], status).toBeTruthy();
    }
  });

  // The help page says only what the product does: no promise of a reply time, a refund or a call back.
  it("helpPromisesNothingTheProductDoesNotKeep", () => {
    for (const [key, value] of [...leaves(en.help), ...leaves(en.report)]) {
      expect(String(value), key).not.toMatch(/refund|guarantee|within \d|24 ?h|call you|we will call|insur/i);
    }
    for (const [key, value] of [...leaves(hi.help), ...leaves(hi.report)]) {
      expect(String(value), key).not.toMatch(/रिफ़ंड|गारंटी|घंटे में|हम फ़ोन करेंगे|बीमा/);
    }
  });
});
