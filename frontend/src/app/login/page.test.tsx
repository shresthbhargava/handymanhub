// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import type { Session } from "@/lib/session/session";
import LoginPage from "./page";

const replace = vi.hoisted(() => vi.fn());
const state = vi.hoisted(() => ({ session: null as Session | null | undefined }));
const services = vi.hoisted(() => ({
  api: {
    pinLogin: vi.fn(async (): Promise<{ role: string }> => ({ role: "WORKER" })),
    emailLogin: vi.fn(async (): Promise<{ role: string }> => ({ role: "CUSTOMER" })),
  },
}));

// The real ROLE_HOME: where a login lands is what these tests check.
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

const MODES = ["worker", "mentor", "customer"] as const;
const mode = (id: (typeof MODES)[number]) => screen.getByRole("button", { name: hi.login.mode[id].label });
const staffLink = () => screen.getByRole("link", { name: hi.login.staff });
const phone = () => screen.queryByLabelText(hi.login.phone);
const pin = () => screen.queryByLabelText(hi.login.pin);
const email = () => screen.queryByLabelText(hi.login.email);
const password = () => screen.queryByLabelText(hi.login.password);
const submit = () => fireEvent.click(screen.getByRole("button", { name: hi.login.submit }));

function logInWithPin(number: string, code: string) {
  fireEvent.change(phone()!, { target: { value: number } });
  fireEvent.change(pin()!, { target: { value: code } });
  submit();
}

function showsPhoneAndPin() {
  expect(phone()).not.toBeNull();
  expect(pin()).not.toBeNull();
  expect(email()).toBeNull();
  expect(password()).toBeNull();
}

function showsEmail() {
  expect(email()).not.toBeNull();
  expect(password()).not.toBeNull();
  expect(phone()).toBeNull();
  expect(pin()).toBeNull();
}

const renderLogin = () => render(<LoginPage />, { wrapper: I18nProvider });

beforeEach(() => {
  state.session = null;
  window.history.replaceState(null, "", "/login/");
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.unstubAllEnvs();
});

describe("login", () => {
  it("loginOffersThreeModesAndStaff", () => {
    renderLogin();

    const group = screen.getByRole("group", { name: hi.login.who });
    expect(within(group).getAllByRole("button")).toHaveLength(3);
    for (const id of MODES) expect(within(group).getByRole("button", { name: hi.login.mode[id].label })).toBeDefined();
    // Workers are most of the users: their mode is the one already open.
    expect(mode("worker").getAttribute("aria-pressed")).toBe("true");
    expect(mode("mentor").getAttribute("aria-pressed")).toBe("false");
    expect(mode("customer").getAttribute("aria-pressed")).toBe("false");
    // A real link, so an admin can keep it as a bookmark.
    expect(staffLink().getAttribute("href")).toBe("#staff");
  });

  it("workerAndMentorModesShowPhoneAndPin", () => {
    renderLogin();
    showsPhoneAndPin();

    for (const id of ["mentor", "worker"] as const) {
      fireEvent.click(mode(id));
      expect(mode(id).getAttribute("aria-pressed")).toBe("true");
      showsPhoneAndPin();
    }
  });

  it("customerAndStaffShowEmail", () => {
    renderLogin();

    fireEvent.click(mode("customer"));
    expect(mode("customer").getAttribute("aria-pressed")).toBe("true");
    showsEmail();

    fireEvent.click(staffLink());
    expect(screen.getByText(hi.login.notStaff)).toBeDefined();
    for (const id of MODES) expect(mode(id).getAttribute("aria-pressed")).toBe("false");
    expect(staffLink().getAttribute("aria-current")).toBe("true");
    expect(screen.getByRole("heading", { name: hi.login.staffTitle })).toBeDefined();
    showsEmail();
    expect(window.location.hash).toBe("#staff");
  });

  // Assessors have no email: the server gives them a phone number and a PIN.
  it("staffCanLogInWithPhoneAndPinForAssessors", async () => {
    services.api.pinLogin.mockResolvedValue({ role: "ASSESSOR" });
    renderLogin();
    fireEvent.click(staffLink());

    fireEvent.click(screen.getByRole("button", { name: hi.login.pinTab }));
    showsPhoneAndPin();
    logInWithPin("9876543210", "123456");

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/assessor/"));
    expect(services.api.pinLogin).toHaveBeenCalledWith("9876543210", "123456");
  });

  // Only the modes themselves: not names every object has, such as toString.
  it("opensInWorkerModeForAnAddressThatNamesNoMode", () => {
    for (const hash of ["#toString", "#constructor", "#__proto__", "#admin", "#"]) {
      window.history.replaceState(null, "", `/login/${hash}`);
      renderLogin();
      expect(mode("worker").getAttribute("aria-pressed"), hash).toBe("true");
      showsPhoneAndPin();
      cleanup();
    }
  });

  it("opensInTheModeItsAddressNames", () => {
    window.history.replaceState(null, "", "/login/#mentor");
    renderLogin();
    expect(mode("mentor").getAttribute("aria-pressed")).toBe("true");
    cleanup();

    window.history.replaceState(null, "", "/login/#staff");
    renderLogin();
    expect(staffLink().getAttribute("aria-current")).toBe("true");
    showsEmail();
  });

  // Review focus 1: the server decides the role, never the mode.
  it("loginModeMismatchGoesToTheAccountsOwnHome", async () => {
    services.api.pinLogin.mockResolvedValue({ role: "MENTOR" });
    renderLogin();

    fireEvent.click(mode("worker"));
    logInWithPin("98765 43210", "123456");

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/mentor/"));
    expect(services.api.pinLogin).toHaveBeenCalledWith("9876543210", "123456");
    expect(screen.queryByRole("alert")).toBeNull();

    // An admin who picked "customer": email is tried, and they land on the admin home.
    cleanup();
    replace.mockClear();
    services.api.emailLogin.mockResolvedValue({ role: "ADMIN" });
    renderLogin();
    fireEvent.click(mode("customer"));
    fireEvent.change(email()!, { target: { value: "a@b.in" } });
    fireEvent.change(password()!, { target: { value: "secret" } });
    submit();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/admin/"));
    expect(services.api.emailLogin).toHaveBeenCalledWith("a@b.in", "secret");
  });

  it("aCustomerLandsOnTheCustomerScreensOnlyWhenTheMarketplaceIsOpen", async () => {
    const logInAsCustomer = () => {
      renderLogin();
      fireEvent.click(mode("customer"));
      fireEvent.change(email()!, { target: { value: "meena@b.in" } });
      fireEvent.change(password()!, { target: { value: "secret" } });
      submit();
    };
    services.api.emailLogin.mockResolvedValue({ role: "CUSTOMER" });
    logInAsCustomer();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
    cleanup();

    replace.mockClear();
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    logInAsCustomer();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/customer/home/"));
  });

  it("customerModeSaysBookingOpensAfterThePilot", () => {
    renderLogin();
    fireEvent.click(mode("customer"));
    expect(screen.getByText(hi.landing.roles.customer.afterPilot)).toBeDefined();
    cleanup();

    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    renderLogin();
    fireEvent.click(mode("customer"));
    expect(screen.queryByText(hi.landing.roles.customer.afterPilot)).toBeNull();
  });

  // Off by default, as on the pilot: no way to a sign-up the server would refuse.
  it("customerModeLinksToSignUpOnlyWhereRegistrationIsOn", () => {
    const signUp = () => screen.queryByRole("link", { name: hi.login.createAccount });
    renderLogin();
    fireEvent.click(mode("customer"));
    expect(signUp()).toBeNull();
    cleanup();

    vi.stubEnv("NEXT_PUBLIC_REGISTRATION_ENABLED", "true");
    window.history.replaceState(null, "", "/login/");
    renderLogin();
    expect(signUp()).toBeNull();
    fireEvent.click(mode("customer"));
    expect(signUp()?.getAttribute("href")).toBe("/register/");
    expect(screen.getByText(hi.login.newHere)).toBeDefined();
    fireEvent.click(mode("worker"));
    expect(signUp()).toBeNull();
  });
});

// What the login did before the modes, in every mode.
describe("login rules", () => {
  it("refusesABadPhoneOrPinBeforeAskingTheServer", () => {
    renderLogin();
    logInWithPin("12345", "123456");
    expect(screen.getByRole("alert").textContent).toBe(hi.login.phoneInvalid);

    fireEvent.click(mode("mentor"));
    expect(screen.queryByRole("alert")).toBeNull();
    logInWithPin("9876543210", "12");
    expect(screen.getByRole("alert").textContent).toBe(hi.login.pinInvalid);
    expect(services.api.pinLogin).not.toHaveBeenCalled();
  });

  it("needsBothEmailAndPassword", () => {
    renderLogin();
    fireEvent.click(mode("customer"));
    fireEvent.change(email()!, { target: { value: "a@b.in" } });
    submit();
    expect(screen.getByRole("alert").textContent).toBe(hi.login.emailRequired);
    expect(services.api.emailLogin).not.toHaveBeenCalled();
  });

  it("saysWhyTheServerRefused", async () => {
    renderLogin();
    for (const [answer, message] of [
      [new ApiError(401, "no"), hi.login.invalid],
      [new ApiError(429, "slow down"), hi.login.tooMany],
      [new TypeError("Failed to fetch"), hi.login.failed],
    ] as const) {
      services.api.pinLogin.mockRejectedValueOnce(answer);
      logInWithPin("9876543210", "123456");
      expect((await screen.findByRole("alert")).textContent).toBe(message);
      // The form is usable again.
      await waitFor(() =>
        expect(screen.getByRole("button", { name: hi.login.submit })).toHaveProperty("disabled", false),
      );
    }
    expect(replace).not.toHaveBeenCalled();
  });

  it("sendsASignedInUserToTheirHome", () => {
    state.session = { userId: 3, role: "MENTOR", name: "Ravi", refreshToken: "r" } as Session;
    renderLogin();
    expect(replace).toHaveBeenCalledWith("/mentor/");
  });
});
