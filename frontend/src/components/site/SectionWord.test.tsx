// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import type { ComponentType, ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import AboutPage from "@/app/about/page";
import CustomersPage from "@/app/customers/page";
import FaqPage from "@/app/faq/page";
import { HomePage } from "@/app/HomePage";
import HowItWorksPage from "@/app/how-it-works/page";
import MentorsPage from "@/app/mentors/page";
import WorkersPage from "@/app/workers/page";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/site/en.json";
import hi from "@/i18n/messages/site/hi.json";

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => ({ api: { logout: vi.fn() }, session: { load: vi.fn(async () => null) }, outbox: { list: vi.fn(async () => []) } }),
  useStoredSession: () => null,
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }), usePathname: () => "/" }));
vi.mock("@/components/site/siteFonts", () => ({
  displayLatin: { variable: "" },
  instrumentSerif: { variable: "" },
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

type Words = typeof hi.bgWords;

const PAGES: [string, ComponentType, keyof Words][] = [
  ["/", () => <HomePage />, "home"],
  ["/how-it-works/", HowItWorksPage, "howItWorks"],
  ["/workers/", WorkersPage, "workers"],
  ["/mentors/", MentorsPage, "mentors"],
  ["/customers/", CustomersPage, "customers"],
  ["/about/", AboutPage, "about"],
  ["/faq/", FaqPage, "faq"],
];

const LOCALES = [
  ["hi", hi],
  ["en", en],
] as const;

function leaves(node: object, prefix = ""): string[] {
  return Object.entries(node).flatMap(([key, value]) =>
    typeof value === "object" && value !== null ? leaves(value, `${prefix}${key}.`) : [prefix + key],
  );
}

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe("giant section words", () => {
  for (const [path, Page, key] of PAGES) {
    it(`everySectionOf ${path} hasItsOwnWordHiddenFromScreenReaders`, () => {
      for (const [locale, messages] of LOCALES) {
        localStorage.setItem("hunarsetu.locale", locale);
        render(<Page />, { wrapper: I18nProvider });
        const main = screen.getByRole("main");

        // Every innermost section: one that holds no section of its own.
        const sections = [...main.querySelectorAll("section")].filter((section) => !section.querySelector("section"));
        expect(sections.length, `${path} ${locale}`).toBeGreaterThan(1);
        for (const section of sections) {
          const label = `${path} ${locale}: ${section.textContent?.slice(0, 40)}`;
          expect(section.querySelectorAll("[data-site-word]").length, label).toBeGreaterThan(0);
        }

        const frames = [...main.querySelectorAll("[data-site-word]")];
        for (const frame of frames) {
          expect(frame.getAttribute("aria-hidden"), `${path} ${locale}`).toBe("true");
          expect(frame.querySelector("a, button, input, [tabindex]")).toBeNull();
        }

        // Each word this page has in the messages is shown, in this language, and no other.
        const expected = Object.values(messages.bgWords[key]).sort();
        expect(frames.map((frame) => frame.textContent).sort(), `${path} ${locale}`).toEqual(expected);
        cleanup();
      }
    });
  }

  it("noPageDrawsARulerGridOrDraftingLine", () => {
    for (const [path, Page] of PAGES) {
      render(<Page />, { wrapper: I18nProvider });
      const classes = [...document.querySelectorAll("[class]")].map((element) => element.getAttribute("class")!);
      for (const name of classes) {
        expect(name, path).not.toMatch(/\bruler\b|draft-grid|ed-arches|ed-brass-horizon|\bdivide-[xy]\b|border-dashed/);
      }
      cleanup();
    }
  });

  it("hindiAndEnglishSiteMessagesHaveTheSameKeys", () => {
    expect(leaves(hi).sort()).toEqual(leaves(en).sort());
  });
});
