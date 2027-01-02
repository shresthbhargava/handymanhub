// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import type { Session } from "@/lib/session/session";
import RegisterPage from "./page";

const replace = vi.hoisted(() => vi.fn());
const state = vi.hoisted(() => ({ session: null as Session | null | undefined }));
const services = vi.hoisted(() => ({
  api: { register: vi.fn(async (): Promise<{ role: string }> => ({ role: "CUSTOMER" })) },
}));

// The real ROLE_HOME: where a sign-up lands is what these tests check.
vi.mock("@/lib/services", async (original) => ({
  ...(await original<typeof import("@/lib/services")>()),
  useServices: () => services,
  useStoredSession: () => state.session,
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }) }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const t = hi.register;
const renderPage = () => render(<RegisterPage />, { wrapper: I18nProvider });

function signUp(name: string, email: string, password: string) {
  fireEvent.change(screen.getByLabelText(t.name), { target: { value: name } });
  fireEvent.change(screen.getByLabelText(t.email), { target: { value: email } });
  fireEvent.change(screen.getByLabelText(t.password), { target: { value: password } });
  fireEvent.click(screen.getByRole("button", { name: t.submit }));
}

beforeEach(() => {
  state.session = null;
  vi.stubEnv("NEXT_PUBLIC_REGISTRATION_ENABLED", "true");
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.unstubAllEnvs();
});

describe("sign-up", () => {
  it("isClosedUnlessThisBuildOffersIt", () => {
    vi.stubEnv("NEXT_PUBLIC_REGISTRATION_ENABLED", "");
    renderPage();

    expect(screen.getByRole("heading", { level: 1, name: t.title })).toBeDefined();
    expect(screen.getByText(t.closed)).toBeDefined();
    expect(screen.queryByLabelText(t.password)).toBeNull();
    expect(screen.getByRole("link", { name: t.logIn }).getAttribute("href")).toBe("/login/#customer");
  });

  it("hasItsGiantWord", () => {
    const { container } = renderPage();
    expect(container.querySelector("[data-screen-word]")?.getAttribute("data-screen-word")).toBe(hi.screenWord.register);
  });

  it("checksEveryFieldBeforeAskingTheServer", () => {
    renderPage();

    signUp(" ", "not-an-email", "Seven77");

    expect(screen.getByText(t.nameRequired)).toBeDefined();
    expect(screen.getByText(t.emailInvalid)).toBeDefined();
    expect(screen.getByText(t.passwordShort)).toBeDefined();
    expect(screen.getByLabelText(t.password).getAttribute("aria-invalid")).toBe("true");
    expect(services.api.register).not.toHaveBeenCalled();
  });

  it("signsTheCustomerUpAndInAndOpensTheCustomerScreens", async () => {
    renderPage();

    signUp("  Meena Sharma ", " meena@example.org ", "Eight888");

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/customer/home/"));
    expect(services.api.register).toHaveBeenCalledWith("Meena Sharma", "meena@example.org", "Eight888");
  });

  it.each<[string, unknown, string]>([
    ["the email is taken", new ApiError(400, { message: "Email already registered: meena@example.org" }), t.emailTaken],
    ["the password is too short", new ApiError(400, { fieldErrors: { password: "too short" } }), t.passwordShort],
    ["another field is refused", new ApiError(400, { fieldErrors: { name: "bad" } }), t.invalid],
    ["too many attempts", new ApiError(429, { message: "Too many attempts" }), hi.login.tooMany],
    ["the server's switch is off", new ApiError(403, { message: "Registration is closed" }), t.closed],
    ["the server has no sign-up", new ApiError(404, null), t.closed],
    ["there is no network", new TypeError("Failed to fetch"), t.failed],
    ["the server fails", new ApiError(500, null), t.failed],
  ])("saysWhyWhen %s", async (_why, error, message) => {
    services.api.register.mockRejectedValueOnce(error);
    renderPage();

    signUp("Meena", "meena@example.org", "Eight888");

    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toBe(message);
    expect(replace).not.toHaveBeenCalled();
    // The form is kept, to try again.
    expect((screen.getByLabelText(t.email) as HTMLInputElement).value).toBe("meena@example.org");
    expect(screen.getByRole("button", { name: t.submit }).hasAttribute("disabled")).toBe(false);
  });

  it("sendsSomeoneSignedInToTheirHome", () => {
    state.session = { userId: 5, role: "WORKER", name: "Asha", refreshToken: "r1" };
    renderPage();
    expect(replace).toHaveBeenCalledWith("/worker/");
  });
});
