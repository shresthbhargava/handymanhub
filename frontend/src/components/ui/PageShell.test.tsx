// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { PageShell } from "./PageShell";
import { BackLink, Screen, ScreenHead, Title } from "./Screen";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

afterEach(cleanup);

describe("PageShell", () => {
  it("putsTheTitleTheActionsAndTheContentInPlace", () => {
    render(
      <PageShell title="My bookings" word="bookings" actions={<button type="button">Log out</button>}>
        <p>Nothing booked yet.</p>
      </PageShell>,
      { wrapper: I18nProvider },
    );

    const main = screen.getByRole("main");
    expect(within(main).getByRole("heading", { level: 1 }).textContent).toBe("My bookings");
    expect(within(main).getByText("Nothing booked yet.")).toBeDefined();
    const banner = screen.getByRole("banner");
    expect(within(banner).getByRole("button", { name: "Log out" })).toBeDefined();
    expect(within(banner).getByRole("link", { name: hi.common.appName }).getAttribute("href")).toBe("/");
  });

  it("drawsADarkBandForTheHeaderAndTitleAndACreamBodyUnderIt", () => {
    const { container } = render(
      <PageShell title="Log in" word="login" actions={<button type="button">English</button>}>
        <p>Who are you?</p>
      </PageShell>,
      { wrapper: I18nProvider },
    );

    const bands = [...container.querySelectorAll("[data-screen-band]")];
    // The header's bar and the title under it, both in the dark band's colours.
    expect(bands.map((band) => band.classList.contains("band-dark"))).toEqual([true, true]);
    expect(bands[0]).toBe(screen.getByRole("banner"));
    expect(bands[1].contains(screen.getByRole("heading", { level: 1 }))).toBe(true);
    expect(bands[1].classList.contains("screen-band")).toBe(true);
    // The content is on the cream: the main's, outside any dark band.
    const main = screen.getByRole("main");
    expect(main.hasAttribute("data-screen-body")).toBe(true);
    expect(main.classList.contains("band-dark")).toBe(false);
    expect(screen.getByText("Who are you?").closest(".band-dark")).toBeNull();
    expect(screen.getByText("Who are you?").parentElement).toBe(main);
  });
});

describe("Screen", () => {
  it("putsItsBackLinkAndTitleInTheDarkBandAndTheRestOnTheCream", () => {
    const header = (
      <>
        <BackLink href="/worker/">Back</BackLink>
        <Title>My bookings</Title>
        <p>Offline</p>
      </>
    );
    render(
      <Screen word="bookings">
        {header}
        <p className="experimental">Experimental</p>
        <Title>Not the head</Title>
      </Screen>,
      { wrapper: I18nProvider },
    );

    const main = screen.getByRole("main");
    expect(main.hasAttribute("data-screen-body")).toBe(true);
    const band = main.querySelector(":scope > [data-screen-band]")!;
    expect(band.classList.contains("band-dark")).toBe(true);
    expect(band.classList.contains("screen-band")).toBe(true);
    expect(within(band as HTMLElement).getByRole("link", { name: "Back" }).getAttribute("href")).toBe("/worker/");
    expect(within(band as HTMLElement).getByRole("heading", { level: 1 }).textContent).toBe("My bookings");
    // Only the head: what follows stays on the cream, a child of the main as before, in order.
    for (const text of ["Offline", "Experimental", "Not the head"]) {
      const element = screen.getByText(text);
      expect(element.closest(".band-dark"), text).toBeNull();
      expect(element.parentElement, text).toBe(main);
    }
    expect([...main.children].slice(1).map((child) => child.textContent)).toEqual([
      "BackMy bookings",
      "Offline",
      "Experimental",
      "Not the head",
    ]);
  });

  it("takesAScreenHeadIntoTheBandAndDrawsNoBandWithoutAHead", () => {
    const { unmount } = render(
      <Screen word="customer">
        <ScreenHead className="flex">
          <Title>Find a worker</Title>
          <a href="/customer/bookings/">My bookings</a>
        </ScreenHead>
        <p>Search</p>
      </Screen>,
      { wrapper: I18nProvider },
    );
    const band = screen.getByRole("main").querySelector("[data-screen-band]") as HTMLElement;
    expect(within(band).getByRole("link", { name: "My bookings" })).toBeDefined();
    expect(screen.getByText("Search").closest("[data-screen-band]")).toBeNull();
    unmount();

    render(
      <Screen word="mentor">
        <p>Only content</p>
      </Screen>,
      { wrapper: I18nProvider },
    );
    expect(screen.getByRole("main").querySelector("[data-screen-band]")).toBeNull();
  });
});
