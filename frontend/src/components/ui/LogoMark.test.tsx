// @vitest-environment jsdom
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import LoginPage from "@/app/login/page";
import { AppHeader } from "@/components/AppHeader";
import { SiteFooter } from "@/components/site/SiteFooter";
import { SiteHeader } from "@/components/site/SiteHeader";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { LogoMark } from "./LogoMark";

const services = vi.hoisted(() => ({
  api: { logout: vi.fn() },
  session: { load: vi.fn(async () => null) },
  outbox: { list: vi.fn(async () => []) },
}));
const who = vi.hoisted(() => ({ session: null as null | { userId: number; role: string; name: string } }));

vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => services,
  useStoredSession: () => who.session,
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/",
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
  who.session = null;
});

const PUBLIC = join(dirname(fileURLToPath(import.meta.url)), "../../../public");

/** The home link beside the name holds the mark, hidden as the name already says it. */
function expectMarkInHomeLink(scope: HTMLElement) {
  const home = within(scope).getByRole("link", { name: new RegExp(hi.common.appName) });
  expect(home.getAttribute("href")).toBe("/");
  const marks = home.querySelectorAll("svg[data-logo-mark]");
  expect(marks.length).toBe(1);
  expect(marks[0].getAttribute("aria-hidden")).toBe("true");
}

describe("LogoMark", () => {
  it("isAnImageWithItsNameWhenAloneAndHiddenBesideTheName", () => {
    render(<LogoMark title="HunarSetu" size={48} />);
    const alone = screen.getByRole("img", { name: "HunarSetu" });
    expect(alone.getAttribute("width")).toBe("48");
    cleanup();

    const { container } = render(<LogoMark />);
    expect(container.querySelector("svg")!.getAttribute("aria-hidden")).toBe("true");
    expect(screen.queryByRole("img")).toBeNull();
  });

  it("isInTheAppHeader", () => {
    who.session = { userId: 1, role: "WORKER", name: "Asha" };
    render(<AppHeader />, { wrapper: I18nProvider });
    expectMarkInHomeLink(screen.getByRole("banner"));
  });

  it("isOnTheLogin", () => {
    render(<LoginPage />, { wrapper: I18nProvider });
    expectMarkInHomeLink(screen.getByRole("banner"));
  });

  it("isInTheSitesHeaderAndFooter", () => {
    render(
      <>
        <SiteHeader />
        <SiteFooter />
      </>,
      { wrapper: I18nProvider },
    );
    expectMarkInHomeLink(screen.getByRole("banner"));
    expect(screen.getByRole("contentinfo").querySelectorAll("svg[data-logo-mark]").length).toBe(1);
  });

  it("isTheTabIcon", () => {
    const svg = readFileSync(join(PUBLIC, "icon.svg"), "utf8");
    expect(svg).toContain('fill="#c84b2a"');
    expect(svg).toContain('d="M21 38 Q32 22 43 38"');
  });
});

describe("manifest", () => {
  const manifest = JSON.parse(readFileSync(join(PUBLIC, "manifest.webmanifest"), "utf8")) as {
    theme_color: string;
    background_color: string;
    icons: { src: string; sizes: string; type: string; purpose: string }[];
  };

  it("listsAMaskableIconAndPlainOnes", () => {
    const maskable = manifest.icons.filter((icon) => icon.purpose.split(" ").includes("maskable"));
    expect(maskable.map((icon) => [icon.src, icon.sizes])).toEqual([["/icons/icon-maskable-512.png", "512x512"]]);
    // A maskable icon is cropped: the plain ones are not also offered for cropping.
    const plain = manifest.icons.filter((icon) => icon.purpose === "any").map((icon) => icon.sizes);
    expect(plain).toEqual(["192x192", "512x512"]);
    expect(manifest.theme_color).toBe("#0e0e0d");
    // The splash screen is the screens' cream; the bar above it, the dark band's obsidian.
    expect(manifest.background_color).toBe("#f4f1ea");
  });

  it("everyIconIsAPngOfItsStatedSize", () => {
    for (const icon of manifest.icons) {
      const png = readFileSync(join(PUBLIC, icon.src));
      expect(png.subarray(1, 4).toString("latin1"), icon.src).toBe("PNG");
      expect(`${png.readUInt32BE(16)}x${png.readUInt32BE(20)}`, icon.src).toBe(icon.sizes);
    }
  });
});
