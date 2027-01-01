/**
 * Which built files a phone saves at install (scripts/build-sw.mjs).
 *
 * The public marketing pages and what only they show stay online-only: a
 * worker's phone has little room and pays for its data, and nothing offline
 * needs them. The homepage is the exception: it is the app's start page.
 */

// Paths relative to out/, as build-sw.mjs lists them.
const MARKETING = /^(?:photos\/|og-card\.png$|icon\.svg$|(?:about|faq|how-it-works|workers|mentors|customers)\/)/;

/** The fonts only the marketing pages load (components/site/siteFonts.ts). */
export const MARKETING_FONT_FAMILIES = ["IBM Plex Sans", "Instrument Serif"];

const FONT_FACE = /@font-face\s*\{([^}]*)\}/g;
const FAMILY = /font-family:\s*(["']?)([^;"'}]+)\1/;
const URL_REF = /url\(\s*(["']?)([^)"']+)\1\s*\)/g;

/**
 * The font files that only marketing fonts use, read from the built CSS.
 * A file any other family also uses (the app's Baloo 2 and Mukta) is kept.
 *
 * @param {{ file: string, css: string }[]} stylesheets paths relative to out/
 * @param {string[]} families
 * @returns {Set<string>} paths relative to out/
 */
export function marketingFontFiles(stylesheets, families = MARKETING_FONT_FAMILIES) {
  const marketing = new Set();
  const other = new Set();
  for (const { file, css } of stylesheets) {
    for (const [, face] of css.matchAll(FONT_FACE)) {
      const family = face.match(FAMILY)?.[2].trim();
      if (!family) continue;
      const into = families.includes(family) ? marketing : other;
      for (const [, , ref] of face.matchAll(URL_REF)) {
        if (/^(?:[a-z]+:|\/\/)/i.test(ref)) continue;
        into.add(decodeURIComponent(new URL(ref, `https://out.invalid/${file}`).pathname.slice(1)));
      }
    }
  }
  return new Set([...marketing].filter((font) => !other.has(font)));
}

/**
 * @param {string} file path relative to out/
 * @param {Set<string>} marketingFonts from marketingFontFiles
 */
export function savedOffline(file, marketingFonts) {
  return !MARKETING.test(file) && !marketingFonts.has(file);
}
