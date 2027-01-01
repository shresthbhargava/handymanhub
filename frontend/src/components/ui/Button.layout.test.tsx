import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import tailwind from "@tailwindcss/postcss";
import { chromium, type Browser } from "@playwright/test";
// Installed with @tailwindcss/postcss (and Next), whose own copy of its types differs from vite's.
import postcss, { type AcceptedPlugin } from "postcss";
import { renderToStaticMarkup } from "react-dom/server";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import hi from "@/i18n/messages/hi.json";
import { Button } from "./Button";

// Review Focus 2: long Hindi labels wrap inside their button at 360 px, never
// past the screen's edge. jsdom has no layout, so this measures in Chromium,
// with the real stylesheet compiled from globals.css.

const FRONTEND = join(dirname(fileURLToPath(import.meta.url)), "../../..");
const SRC = join(FRONTEND, "src");
const SCREEN = 360;
const GUTTER = 16;

function sourceFiles(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return sourceFiles(path);
    return entry.name.endsWith(".tsx") && !entry.name.includes(".test.") ? [path] : [];
  });
}

function lookUp(path: string): unknown {
  return path.split(".").reduce<unknown>((node, key) => (node as Record<string, unknown> | undefined)?.[key], hi);
}

/**
 * Every Hindi label the source puts in a <Button>, or in a link drawn as one:
 * each t("key") inside such an element, resolved through its useTranslations namespace.
 */
function hindiButtonLabels(): string[] {
  const labels = new Set<string>();
  for (const file of sourceFiles(SRC)) {
    const source = readFileSync(file, "utf8");
    const namespaces = new Map<string, string>();
    for (const [, name, namespace] of source.matchAll(/const (t\w*) = useTranslations\((?:"([\w.]+)")?\)/g)) {
      namespaces.set(name, namespace ?? "");
    }
    const buttons = [
      ...source.matchAll(/<Button\b[\s\S]*?<\/Button>/g),
      // A link's opening tag may hold "=>", never a bare ">".
      ...source.matchAll(/<(Link|a)\s(?:=>|[^>])*?(?:compactB|b)uttonClass\((?:=>|[^>])*>[\s\S]*?<\/\1>/g),
    ];
    for (const [block] of buttons) {
      for (const [, name, args] of block.matchAll(/\b(t\w*)\(([^()]*)\)/g)) {
        if (!namespaces.has(name)) continue;
        for (const [, key] of args.matchAll(/"([\w.]+)"/g)) {
          const namespace = namespaces.get(name);
          const text = lookUp(namespace ? `${namespace}.${key}` : key);
          // A number or a name fills a placeholder: a long one.
          if (typeof text === "string") labels.add(text.replace(/\{[^}]+\}/g, "रामेश्वर प्रसाद"));
        }
      }
    }
  }
  return [...labels];
}

const CHROMIUM_PATHS = ["/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser"];

function chromiumPath(): string | undefined {
  const own = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE;
  if (own) return own;
  if (existsSync(chromium.executablePath())) return undefined;
  return CHROMIUM_PATHS.find((path) => existsSync(path));
}

let browser: Browser;
let css: string;

beforeAll(async () => {
  const from = join(SRC, "app/globals.css");
  css = (await postcss([tailwind({ base: FRONTEND }) as AcceptedPlugin]).process(readFileSync(from, "utf8"), { from }))
    .css;
  browser = await chromium.launch({ executablePath: chromiumPath() });
}, 60_000);

afterAll(async () => {
  await browser?.close();
});

/** Each button's overflow and edges, laid out in a 360 px screen. */
async function layOut(buttons: string) {
  const page = await browser.newPage({ viewport: { width: SCREEN, height: 800 } });
  await page.setContent(
    `<!doctype html><html lang="hi"><head><style>${css}</style></head>` +
      `<body><main class="ds" style="padding: 0 ${GUTTER}px">${buttons}</main></body></html>`,
  );
  const measured = await page.evaluate(() => ({
    page: document.documentElement.scrollWidth,
    buttons: [...document.querySelectorAll("button")].map((button) => {
      const box = button.getBoundingClientRect();
      return { scroll: button.scrollWidth, client: button.clientWidth, right: box.right, height: box.height };
    }),
  }));
  await page.close();
  return measured;
}

describe("Button at 360 px", () => {
  it("longestHindiButtonFits", async () => {
    const labels = hindiButtonLabels();
    // The scan found the app's buttons, not nothing.
    expect(labels.length).toBeGreaterThan(20);
    expect(labels).toContain(hi.capture.save);
    expect(labels).not.toContain(hi.login.staffIntro);
    const longest = labels.reduce((a, b) => (b.length > a.length ? b : a));
    console.log(`Longest Hindi button label (${labels.length} found): ${longest}`);

    const markup = renderToStaticMarkup(
      <>
        <Button variant="primary" className="w-full">
          {longest}
        </Button>
        {/* Not stretched: it must still stop at the edge and wrap. */}
        <Button variant="secondary">{longest}</Button>
        <Button variant="danger" size="compact">
          {longest}
        </Button>
      </>,
    );
    const { page, buttons } = await layOut(markup);

    expect(page, `"${longest}" widens the page`).toBeLessThanOrEqual(SCREEN);
    for (const button of buttons) {
      expect(button.scroll, `"${longest}" overflows its button`).toBeLessThanOrEqual(button.client);
      expect(button.right).toBeLessThanOrEqual(SCREEN - GUTTER + 0.5);
    }
  }, 60_000);

  // The measurement can see a label that needs two lines: this one does, and wraps.
  it("wrapsALabelTooLongForOneLineInsteadOfOverflowing", async () => {
    const long = `${hi.passport.revoke} ${hi.passport.confirm.yes} ${hi.bookings.complete}`;
    const { page, buttons } = await layOut(renderToStaticMarkup(<Button variant="secondary">{long}</Button>));

    expect(page).toBeLessThanOrEqual(SCREEN);
    expect(buttons[0].scroll).toBeLessThanOrEqual(buttons[0].client);
    // More than one line of 16 px text: it wrapped.
    expect(buttons[0].height).toBeGreaterThan(60);
  }, 60_000);
});
