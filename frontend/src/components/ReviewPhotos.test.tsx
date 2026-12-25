// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ReviewPhotos } from "./ReviewPhotos";

const alt = (n: number) => hi.capture.photoAlt.replace("{number}", String(n));
const photo = (n: number) => screen.queryByRole("img", { name: alt(n) });
const fail = (n: number) => act(async () => void fireEvent.error(photo(n)!));

afterEach(cleanup);

function show(refresh: () => Promise<string[] | null>) {
  render(
    <StrictMode>
      <I18nProvider>
        <ReviewPhotos urls={["/old-1", "/old-2"]} refresh={refresh} />
      </I18nProvider>
    </StrictMode>,
  );
}

describe("ReviewPhotos", () => {
  it("asksForFreshUrlsOnceThenShowsAPlaceholderWithARetry", async () => {
    let answer!: (urls: string[]) => void;
    const refresh = vi.fn(() => new Promise<string[] | null>((resolve) => (answer = resolve)));
    show(refresh);

    // Both fail together: one request for both.
    await fail(1);
    await fail(2);
    expect(refresh).toHaveBeenCalledTimes(1);
    await act(async () => answer(["/new-1", "/new-2"]));
    expect(photo(1)!.getAttribute("src")).toBe("/new-1");
    expect(photo(2)!.getAttribute("src")).toBe("/new-2");

    // Failing again asks nothing more.
    await fail(1);
    await fail(2);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(screen.getByText(hi.mentor.photoFailed.replace("{number}", "1"))).toBeDefined();
    expect(photo(1)).toBeNull();

    // Only the person asks again.
    fireEvent.click(screen.getByRole("button", { name: hi.mentor.retryPhoto.replace("{number}", "1") }));
    expect(refresh).toHaveBeenCalledTimes(2);
    await act(async () => answer(["/newer-1", "/newer-2"]));
    expect(photo(1)!.getAttribute("src")).toBe("/newer-1");
    expect(photo(2)).toBeNull();
  });

  it("endsAtThePlaceholderWhenFreshUrlsCannotBeHad", async () => {
    const refresh = vi.fn(async () => null);
    show(refresh);
    await fail(1);
    await fail(1);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(screen.getByText(hi.mentor.photoFailed.replace("{number}", "1"))).toBeDefined();
  });
});
