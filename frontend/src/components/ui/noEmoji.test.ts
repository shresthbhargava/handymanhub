import { readdirSync, readFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import en from "@/i18n/messages/en.json";
import hi from "@/i18n/messages/hi.json";

// Some Windows browsers draw emoji as "??". The screens use inline SVG
// (components/ui/icons.tsx) or nothing, and the copy uses words.

const SRC = join(dirname(fileURLToPath(import.meta.url)), "../..");
// Pictographs, dingbats, arrows-and-symbols blocks, and the emoji presentation selector.
const EMOJI = /[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{2300}-\u{23FF}\u{FE0F}]/u;

function files(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return files(path);
    return /\.(tsx?|css)$/.test(entry.name) && !entry.name.includes(".test.") ? [path] : [];
  });
}

const strings = (node: unknown): string[] =>
  typeof node === "string" ? [node] : node && typeof node === "object" ? Object.values(node).flatMap(strings) : [];

describe("no emoji", () => {
  it("noEmojiInTheSource", () => {
    const found = files(SRC).flatMap((file) =>
      readFileSync(file, "utf8")
        .split("\n")
        .flatMap((line, i) => (EMOJI.test(line) ? [`${relative(SRC, file)}:${i + 1}: ${line.trim()}`] : [])),
    );
    expect(found).toEqual([]);
  });

  it("noEmojiInTheMessages", () => {
    expect(strings(hi).filter((text) => EMOJI.test(text))).toEqual([]);
    expect(strings(en).filter((text) => EMOJI.test(text))).toEqual([]);
  });

  // The scan can see one: this string has one.
  it("seesAnEmojiWhenThereIsOne", () => {
    expect(EMOJI.test("\u{1F4F7} photo")).toBe(true);
    expect(EMOJI.test("\u26A0\uFE0F warning")).toBe(true);
    expect(EMOJI.test("फ़ोटो जोड़ें")).toBe(false);
  });
});
