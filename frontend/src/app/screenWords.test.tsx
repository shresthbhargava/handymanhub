// @vitest-environment jsdom
import "fake-indexeddb/auto";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { cleanup, render } from "@testing-library/react";
import type { ComponentType, ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import AdminPage from "@/app/admin/page";
import AdminWorkersPage from "@/app/admin/workers/page";
import LoginPage from "@/app/login/page";
import MentorPage from "@/app/mentor/page";
import RegisterPage from "@/app/register/page";
import WorkerPage from "@/app/worker/page";
import { VerifyView } from "@/components/VerifyView";
import type { ScreenWordKey } from "@/components/ui/ScreenWord";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/en.json";
import hi from "@/i18n/messages/hi.json";

// Every request fails as if offline: only the frame of each screen matters here.
const services = vi.hoisted(() => ({
  api: { request: vi.fn(async () => Promise.reject(new TypeError("Failed to fetch"))), logout: vi.fn() },
  session: { load: vi.fn(async () => null), loadSaved: vi.fn(async () => undefined), keepSaved: vi.fn(async () => {}) },
  outbox: {
    activeId: null,
    list: vi.fn(async () => []),
    drain: vi.fn(async () => {}),
    wakeNetworkWaiting: vi.fn(async () => {}),
    subscribe: () => () => {},
  },
}));
const who = vi.hoisted(() => ({ session: null as null | { userId: number; role: string; name: string; refreshToken: string } }));

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => services,
  useStoredSession: () => who.session,
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.clearAllMocks();
});

const as = (role: string) => ({ userId: 5, role, name: "Asha", refreshToken: "r1" });

const SCREENS: [string, ComponentType, ScreenWordKey, ReturnType<typeof as> | null][] = [
  ["/login/", LoginPage, "login", null],
  ["/register/", RegisterPage, "register", null],
  ["/verify/", () => <VerifyView outcome={null} tradeNames={{}} onPaste={() => {}} />, "verify", null],
  ["/worker/", WorkerPage, "worker", as("WORKER")],
  ["/mentor/", MentorPage, "mentor", as("MENTOR")],
  ["/admin/", AdminPage, "admin", as("ADMIN")],
  ["/admin/workers/", AdminWorkersPage, "adminWorkers", as("ADMIN")],
];

describe("the giant word behind each app screen", () => {
  for (const [path, Screen, key, session] of SCREENS) {
    it(`${path} showsItsWordHiddenFromScreenReadersAndOutOfTheWay`, () => {
      for (const [locale, messages] of [
        ["hi", hi],
        ["en", en],
      ] as const) {
        localStorage.setItem("hunarsetu.locale", locale);
        who.session = session;
        const { container } = render(<Screen />, { wrapper: I18nProvider });

        const words = container.querySelectorAll("[data-screen-word]");
        expect(words.length, `${path} ${locale}`).toBe(1);
        const word = words[0];
        expect(word.getAttribute("data-screen-word")).toBe(messages.screenWord[key]);
        expect(word.getAttribute("aria-hidden")).toBe("true");
        expect(word.classList.contains("screen-word")).toBe(true);
        // Drawn by CSS from the attribute: nothing inside to read, tap or focus.
        expect(word.childNodes.length).toBe(0);
        expect(word.textContent).toBe("");
        // Behind the screen's own content, inside its main.
        expect(word.closest("main")).not.toBeNull();
        cleanup();
      }
    });
  }

  it("isNeverATargetStaysInTheWindowAndKeepsStillForReducedMotion", () => {
    const css = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "globals.css"), "utf8");
    const rule = css.match(/\n {2}\.screen-word \{([^}]*)\}/)?.[1] ?? "";
    expect(rule).toContain("position: fixed;");
    expect(rule).toContain("z-index: -1;");
    expect(rule).toContain("pointer-events: none;");
    expect(rule).toContain("overflow: clip;");
    expect(css).toMatch(/prefers-reduced-motion: reduce\)\s*\{\s*\.screen-word::before\s*\{\s*animation: none !important;/);
  });

  it("everyWordIsShortAndHasNoEmptyTranslation", () => {
    for (const messages of [hi, en]) {
      for (const word of Object.values(messages.screenWord)) {
        expect(word.trim()).not.toBe("");
        expect(word.length).toBeLessThanOrEqual(10);
      }
    }
  });
});
