import { describe, expect, it } from "vitest";
import { SORTS } from "@/lib/workerSearch";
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
const placeholders = (text: unknown) => [...String(text).matchAll(/\{(\w+)\}/g)].map(([, name]) => name).sort();

describe("find-workers messages", () => {
  it("hiAndEnHaveMatchingKeys", () => {
    expect(keys(hi)).toEqual(keys(en));
  });

  it("hiAndEnUseTheSamePlaceholders", () => {
    const english = new Map(leaves(en));
    for (const [key, value] of leaves(hi)) expect(placeholders(value), key).toEqual(placeholders(english.get(key)));
  });

  it("noEmptyStringsOrEmoji", () => {
    for (const [key, value] of [...leaves(hi), ...leaves(en)]) {
      expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
      expect(EMOJI.test(String(value)), key).toBe(false);
    }
  });

  it("namesEverySort", () => {
    for (const messages of [hi, en]) expect(Object.keys(messages.form.sorts).sort()).toEqual([...SORTS].sort());
  });

  // What the card shows from mentors and from customers are two things, said apart.
  it("keepsTheMentorsCheckAndTheCustomerRatingApart", () => {
    for (const messages of [hi, en]) {
      expect(messages.card.mentor).not.toEqual(messages.card.customers);
      expect(messages.card.verified).not.toMatch(/rating|रेटिंग/i);
    }
  });
});
