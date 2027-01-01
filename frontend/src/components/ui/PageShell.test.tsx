// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { PageShell } from "./PageShell";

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
});
