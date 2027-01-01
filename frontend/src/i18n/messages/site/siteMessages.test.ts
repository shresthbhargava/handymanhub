import { describe, expect, it } from "vitest";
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

describe("site messages", () => {
  it("hiAndEnHaveMatchingKeys", () => {
    expect(keys(hi)).toEqual(keys(en));
  });

  it("noEmptyStringsOrEmoji", () => {
    for (const [key, value] of [...leaves(hi), ...leaves(en)]) {
      expect(typeof value === "string" && value.trim() !== "", key).toBe(true);
      expect(EMOJI.test(String(value)), key).toBe(false);
    }
  });

  it("keepsExperimentalLabelVerbatim", () => {
    expect(hi.footer.experimental).toBe("प्रयोगात्मक — यह प्रमाणपत्र नहीं है");
    expect(en.footer.experimental).toBe("Experimental — not a certification");
    expect(hi.howItWorks.scoreBox.label).toBe("प्रयोगात्मक — यह प्रमाणपत्र नहीं है");
    expect(en.howItWorks.scoreBox.label).toBe("Experimental — not a certification");
  });

  // The photos are generated: no alt text may pass anyone off as a pilot participant.
  it("photoAltTextNamesNoOneAndClaimsNoPilotParticipant", () => {
    for (const messages of [hi, en]) {
      const { caption, ...alts } = messages.photos;
      expect(caption.trim()).not.toBe("");
      for (const [key, alt] of Object.entries(alts)) {
        expect(alt, key).not.toMatch(/pilot|पायलट|HunarSetu|हुनरसेतु|mentor|मेंटर/i);
      }
    }
  });
});
