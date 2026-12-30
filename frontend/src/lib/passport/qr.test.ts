import encodeQR from "qr";
import { decodeQR } from "qr/decode.js";
import { describe, expect, it } from "vitest";
import { passportQr, qrPath } from "./qr";

/** The modules drawn as black-on-white pixels, as a phone camera would see them. */
function pixels(modules: boolean[][], scale = 4) {
  const width = modules.length * scale;
  const data = new Uint8Array(width * width * 4).fill(255);
  modules.forEach((row, y) =>
    row.forEach((dark, x) => {
      if (!dark) return;
      for (let dy = 0; dy < scale; dy++)
        for (let dx = 0; dx < scale; dx++) {
          const at = ((y * scale + dy) * width + x * scale + dx) * 4;
          data[at] = data[at + 1] = data[at + 2] = 0;
        }
    }),
  );
  return { width, height: width, data };
}

// The longest token P2 issues is 760 characters, all base64url.
const LONGEST_TOKEN = "eyJhbGciOiJFZERTQSJ9.".padEnd(760, "A_-z9");
// Longer than any origin the app is deployed on.
const LONGEST_URL = `https://hunarsetu-frontend-pilot.example.vercel.app/verify/#${LONGEST_TOKEN}`;

describe("passportQr", () => {
  it("encodesTheLongestPassportLinkAtLevelMAndReadsBackTheSame", () => {
    const qr = passportQr(LONGEST_URL);

    expect(qr.ecc).toBe("medium");
    // Size = 4 x version + 17 modules, plus the quiet zone on each side.
    expect(qr.modules.length).toBe(4 * qr.version + 17 + 8);
    expect(qr.version).toBeLessThanOrEqual(25);
    expect(decodeQR(pixels(qr.modules))).toBe(LONGEST_URL);
  });

  it("fallsBackToLevelLWhenLevelMCannotHoldTheText", () => {
    // Over version 40-M's 2331 bytes, within 40-L's 2953.
    const text = "a".repeat(2600);
    expect(() => encodeQR(text, "raw", { ecc: "medium" })).toThrow();

    const qr = passportQr(text);

    expect(qr.ecc).toBe("low");
    expect(decodeQR(pixels(qr.modules, 2))).toBe(text);
  });

  it("keepsAQuietZoneOfFourModules", () => {
    const { modules } = passportQr("https://example.org/verify/#abc");

    const edge = [
      ...modules.slice(0, 4).flat(),
      ...modules.slice(-4).flat(),
      ...modules.flatMap((row) => [...row.slice(0, 4), ...row.slice(-4)]),
    ];
    expect(edge.some(Boolean)).toBe(false);
    expect(modules[4][4]).toBe(true);
  });
});

describe("qrPath", () => {
  it("drawsEachRunOfDarkModulesAsOneRectangle", () => {
    const modules = [
      [true, true, false, true],
      [false, false, false, false],
      [false, true, true, true],
    ];

    expect(qrPath(modules)).toBe("M0 0h2v1h-2zM3 0h1v1h-1zM1 2h3v1h-3z");
  });

  // What the page draws, read back as a scanner would: the same link.
  it("theDrawnPathOfTheLongestLinkReadsBack", () => {
    const { modules } = passportQr(LONGEST_URL);
    const drawn = modules.map((row) => row.map(() => false));
    for (const [, x, y, run] of qrPath(modules).matchAll(/M(\d+) (\d+)h(\d+)v1h-\d+z/g)) {
      for (let i = 0; i < Number(run); i++) drawn[Number(y)][Number(x) + i] = true;
    }

    expect(drawn).toEqual(modules);
    expect(decodeQR(pixels(drawn))).toBe(LONGEST_URL);
  });
});
