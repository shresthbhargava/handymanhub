// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import { RequireRole } from "./RequireRole";

const replace = vi.fn();
let session: unknown = undefined;

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }),
}));
vi.mock("@/lib/services", () => ({
  useStoredSession: () => session,
}));

afterEach(() => {
  cleanup();
  replace.mockReset();
  session = undefined;
});

function renderGuard() {
  return render(
    <I18nProvider>
      <RequireRole role="MENTOR">
        <p>mentor screen</p>
      </RequireRole>
    </I18nProvider>,
  );
}

describe("RequireRole", () => {
  // "/" is the public homepage now; /start/ sends a signed-out user to the
  // login and anyone else to their own home.
  it("sendsASignedOutUserToTheStartPageNotTheHomepage", () => {
    session = null;
    renderGuard();
    expect(replace).toHaveBeenCalledWith("/start/");
    expect(screen.queryByText("mentor screen")).toBeNull();
  });

  it("sendsAnotherRoleToTheStartPage", () => {
    session = { role: "WORKER" };
    renderGuard();
    expect(replace).toHaveBeenCalledWith("/start/");
  });

  it("showsTheScreenToItsRoleAndWaitsWhileTheSessionLoads", () => {
    session = { role: "MENTOR" };
    renderGuard();
    expect(screen.getByText("mentor screen")).toBeTruthy();
    cleanup();
    session = undefined;
    renderGuard();
    expect(replace).not.toHaveBeenCalled();
  });
});
