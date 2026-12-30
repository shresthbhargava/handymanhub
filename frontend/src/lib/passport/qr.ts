// The encoder only: qr's decoder lives in qr/decode.js and is never bundled.
import encodeQR, { type ErrorCorrection } from "qr";

/** ISO/IEC 18004 asks for a quiet zone of four modules round the symbol. */
const QUIET_ZONE = 4;

export type PassportQr = {
  /** Rows of modules, quiet zone included: true is dark. */
  modules: boolean[][];
  ecc: Extract<ErrorCorrection, "medium" | "low">;
  version: number;
};

/**
 * The QR code for a passport link: level M (15% may be damaged and still
 * read), or L if M cannot hold the text. P2 caps tokens at 760 characters,
 * which M holds by version 25.
 */
export function passportQr(text: string): PassportQr {
  let ecc: PassportQr["ecc"] = "medium";
  let modules: boolean[][];
  try {
    modules = encodeQR(text, "raw", { ecc, border: QUIET_ZONE });
  } catch {
    ecc = "low";
    modules = encodeQR(text, "raw", { ecc, border: QUIET_ZONE });
  }
  return { modules, ecc, version: (modules.length - 2 * QUIET_ZONE - 17) / 4 };
}

/** An SVG path with one rectangle for each horizontal run of dark modules, one unit per module. */
export function qrPath(modules: boolean[][]): string {
  let path = "";
  modules.forEach((row, y) => {
    for (let x = 0; x < row.length; x++) {
      if (!row[x]) continue;
      const start = x;
      while (row[x + 1]) x++;
      const run = x - start + 1;
      path += `M${start} ${y}h${run}v1h-${run}z`;
    }
  });
  return path;
}
