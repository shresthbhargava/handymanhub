import { describe, expect, it } from "vitest";
import { HOME_TRADES, POPULAR_JOBS } from "@/lib/customerHome";
import en from "./en.json";
import hi from "./hi.json";

const EMOJI = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{2300}-\u{23FF}\u{FE0F}]/u;
// Any digit, Latin or Devanagari: a count, a percentage, a "10,000+" has no place in a trust claim.
const DIGIT = /[0-9\u0966-\u096F]/;

function leaves(node: object, prefix = ""): [string, unknown][] {
  return Object.entries(node).flatMap(([key, value]) =>
    typeof value === "object" && value !== null
      ? leaves(value, `${prefix}${key}.`)
      : [[prefix + key, value] as [string, unknown]],
  );
}

const keys = (messages: object) => leaves(messages).map(([key]) => key).sort();

describe("customer home messages", () => {
  it("hiAndEnHaveMatchingKeys", () => {
    expect(keys(hi)).toEqual(keys(en));
  });

  it("noEmptyStringsOrEmoji", () => {
    for (const [key, value] of [...leaves(hi), ...leaves(en)]) {
      expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
      expect(EMOJI.test(String(value)), key).toBe(false);
    }
  });

  it("hasEveryTradeAndJobTheHomeShows", () => {
    for (const messages of [hi, en]) {
      for (const { key } of HOME_TRADES) expect(messages.trades[key].name, key).toBeTruthy();
      for (const { key } of POPULAR_JOBS) expect(messages.jobs[key], key).toBeTruthy();
    }
  });

  // No made-up numbers: the trust strip says what is true of every booking, and counts nothing.
  it("trustStripHasNoStats", () => {
    for (const messages of [hi, en]) {
      for (const [key, value] of leaves(messages.trust)) {
        expect(DIGIT.test(String(value)), key).toBe(false);
        expect(String(value), key).not.toMatch(/[%+]|lakh|लाख|हज़ार|hazaar|thousand|million/i);
      }
    }
  });

  it("namesEachTradeInBothLanguages", () => {
    for (const { key } of HOME_TRADES) {
      expect(hi.trades[key].name).toBe(en.trades[key].other);
      expect(en.trades[key].name).toBe(hi.trades[key].other);
    }
    expect(hi.trades.electrician.name).toBe("बिजली मिस्त्री"); // the catalogue's name_hi (V16)
  });
});
