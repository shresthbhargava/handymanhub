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

// Review fix round 1: what /verify/ says must be true of how it works.
describe("verify messages", () => {
  it("offlineNoteSaysOnlyWhatOfflineCheckingCanDo", () => {
    expect(en.verify.offlineNote).toBe(
      "Open this page with internet to check a passport. Without internet, this phone can check that a passport is genuine only if it can still open this page and has checked a passport here before. Even then it cannot tell whether the passport is still current.",
    );
    expect(hi.verify.offlineNote).toBe(
      "पासपोर्ट जाँचने के लिए यह पेज इंटरनेट के साथ खोलें। बिना इंटरनेट यह फ़ोन पासपोर्ट असली है या नहीं, तभी जाँच सकता है जब यह पेज इस फ़ोन पर बिना इंटरनेट भी खुल जाए और यहाँ पहले कोई पासपोर्ट जाँचा जा चुका हो। तब भी यह नहीं बता सकता कि पासपोर्ट अभी मान्य है या नहीं।",
    );
  });

  it("statusUnknownDoesNotClaimThePhoneIsOffline", () => {
    expect(en.verify.state.status_unknown.body).toContain(
      "could not get an answer from HunarSetu about whether it is still current. Check again later with internet.",
    );
    for (const body of [en.verify.state.status_unknown.body, hi.verify.state.status_unknown.body]) {
      expect(body).not.toMatch(/offline|ऑफ़लाइन/i);
    }
  });

  it("keyUnknownIsGeneralEnoughForAnUnknownFormatToo", () => {
    expect(en.verify.state.key_unknown.body).toBe(
      "This phone cannot check this passport yet. Connect to the internet and open it again; if that does not help, this page may need updating. This does not mean the passport is fake.",
    );
    expect(hi.verify.state.key_unknown.body).toContain("अपडेट");
  });
});

// Review fix round 1: what the worker is told about sharing, in one set of words.
describe("passport messages", () => {
  it("whoCanSeeItIncludesAnyoneItIsPassedOnTo", () => {
    expect(en.passport.about.who).toContain("anyone they pass it on to");
    expect(en.passport.about.who).toContain("not current");
    expect(hi.passport.about.who).toContain("आगे");
    for (const word of ["दिखा", "शेयर"]) expect(hi.passport.about.who).toContain(word);
  });

  it("notCurrentIsAlwaysTheSameWordsInHindi", () => {
    for (const [key, value] of leaves(hi.passport)) {
      expect(String(value), key).not.toMatch(/अमान्य|मान्य न रहें/);
    }
    for (const key of ["revoke", "revoked", "notCurrent"] as const) {
      expect(hi.passport[key], key).toContain("अब मान्य नहीं");
    }
  });

  it("theNameTooLongMessageGivesNoCountTheWorkerCannotCheck", () => {
    // The server counts code points; a Devanagari reader counts akshara
    // (सुनीता is 3 akshara, 6 code points), so a number would read as false.
    expect(en.passport.name.tooLong).not.toMatch(/[0-9०-९]/);
    expect(hi.passport.name.tooLong).not.toMatch(/[0-9०-९]/);
  });
});
