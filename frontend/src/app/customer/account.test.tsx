// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import m from "@/i18n/messages/account/hi.json";
import hi from "@/i18n/messages/hi.json";
import type { AdminProblem, MyProblem, SavedAddress } from "@/lib/api/account";
import type { CustomerBooking } from "@/lib/api/customer";
import { ApiError } from "@/lib/api/errors";
import AdminProblemsPage from "../admin/problems/page";
import AccountPage from "./account/page";
import AddressesPage from "./addresses/page";
import BookPage from "./book/page";
import BookingsPage from "./bookings/page";
import HelpPage from "./help/page";

type Answer = (body: unknown) => unknown;
const answers = vi.hoisted(() => new Map<string, Answer>());
const meena = vi.hoisted(() => ({ userId: 9, role: "CUSTOMER", name: "Meena", refreshToken: "r1", customerId: 41 }));
const state = vi.hoisted(() => ({ params: new URLSearchParams(), session: null as unknown }));
const replace = vi.hoisted(() => vi.fn());
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      const answer = answers.get(`${method} ${path}`);
      if (!answer) throw new TypeError("Failed to fetch");
      return answer(body);
    }),
    logout: vi.fn(async () => {}),
  },
  session: { load: vi.fn(async () => state.session), save: vi.fn(async () => {}) },
  outbox: { list: vi.fn(async () => []) },
}));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => state.session,
  ROLE_HOME: { CUSTOMER: "/customer/home/" },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => state.params,
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const fill = (template: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, String(value)), template);

const address = (id: number, label: string, addressText: string): SavedAddress => ({
  id,
  label,
  addressText,
  pincode: "462016",
  createdAt: "2027-01-10T10:00:00Z",
  updatedAt: "2027-01-10T10:00:00Z",
});

const booking = (id: number, status: CustomerBooking["status"]): CustomerBooking => ({
  id,
  customerId: 41,
  customerName: "Meena",
  workerId: id + 100,
  workerName: `Worker ${id}`,
  contractorId: null,
  contractorName: null,
  skillId: 3,
  skillName: "Electrician",
  scheduledDate: "2027-01-20",
  durationDays: 2,
  status,
  address: "7 Arera Colony",
  notes: null,
  createdAt: "2027-01-10T10:00:00",
});

const problem = (id: number, more: Partial<MyProblem> = {}): MyProblem => ({
  id,
  bookingId: null,
  category: "APP",
  description: "The app froze twice.",
  status: "OPEN",
  createdAt: "2027-01-12T10:00:00Z",
  updatedAt: "2027-01-12T10:00:00Z",
  ...more,
});

const sent = (method: string, path?: string) =>
  services.api.request.mock.calls
    .filter(([m, p]) => m === method && (path === undefined || p === path))
    .map(([, p, body]) => [p, body]);

function open(page: ReactNode, params = "") {
  state.params = new URLSearchParams(params);
  return render(page, { wrapper: I18nProvider });
}

beforeEach(() => {
  answers.clear();
  state.session = meena;
  vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-14T19:30:00Z") });
  Object.defineProperty(navigator, "onLine", { configurable: true, get: () => true });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("the marketplace flag", () => {
  it("accountScreensAreHiddenWhenTheMarketplaceIsOff", async () => {
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "false");
    for (const page of [<AccountPage key="a" />, <AddressesPage key="b" />, <HelpPage key="c" />]) {
      open(page);
      await act(async () => {});
      expect(screen.getByText(hi.landing.roles.customer.afterPilot)).toBeDefined();
      cleanup();
    }
    expect(services.api.request).not.toHaveBeenCalled();
  });
});

describe("my account", () => {
  it("showsNameEmailAndTheWayToTheRest", async () => {
    answers.set("GET /api/v1/me/account", () => ({ name: "Meena", email: "meena@example.in" }));
    open(<AccountPage />);
    expect((await screen.findByLabelText(m.account.name) as HTMLInputElement).value).toBe("Meena");
    expect((screen.getByLabelText(m.account.email) as HTMLInputElement).value).toBe("meena@example.in");
    for (const [label, href] of [
      [m.account.addresses, "/customer/addresses/"],
      [m.account.bookings, "/customer/bookings/"],
      [m.account.help, "/customer/help/"],
      [m.account.home, "/customer/home/"],
    ]) {
      expect(screen.getByRole("link", { name: label }).getAttribute("href")).toBe(href);
    }
    fireEvent.click(screen.getAllByRole("button", { name: m.account.logout }).at(-1)!);
    await waitFor(() => expect(services.api.logout).toHaveBeenCalled());
  });

  it("saysWhenTheAccountCannotBeRead", async () => {
    answers.set("GET /api/v1/me/account", () => {
      throw new ApiError(500, null);
    });
    open(<AccountPage />);
    expect((await screen.findByRole("alert")).textContent).toContain(m.account.failed);
    answers.set("GET /api/v1/me/account", () => ({ name: "Meena", email: "meena@example.in" }));
    fireEvent.click(screen.getByRole("button", { name: m.account.retry }));
    expect(await screen.findByLabelText(m.account.name)).toBeDefined();
  });

  it("renamesAfterCheckingTheLengthAndUpdatesTheStoredName", async () => {
    answers.set("GET /api/v1/me/account", () => ({ name: "Meena", email: "meena@example.in" }));
    answers.set("PUT /api/v1/me/account/name", (body) => ({ ...(body as object), email: "meena@example.in" }));
    open(<AccountPage />);
    const name = await screen.findByLabelText(m.account.name);
    fireEvent.change(name, { target: { value: " M " } });
    fireEvent.click(screen.getByRole("button", { name: m.account.saveName }));
    expect(await screen.findByText(m.account.nameInvalid)).toBeDefined();
    expect(sent("PUT")).toEqual([]);

    fireEvent.change(name, { target: { value: "  Meena Devi " } });
    fireEvent.click(screen.getByRole("button", { name: m.account.saveName }));
    expect(await screen.findByText(m.account.nameSaved)).toBeDefined();
    expect(sent("PUT")).toEqual([["/api/v1/me/account/name", { name: "Meena Devi" }]]);
    expect(services.session.save).toHaveBeenCalledWith({ ...meena, name: "Meena Devi" });
  });

  it("changesThePasswordKeepingThisPhonesSession", async () => {
    answers.set("GET /api/v1/me/account", () => ({ name: "Meena", email: "meena@example.in" }));
    answers.set("POST /api/v1/me/account/password", () => undefined);
    open(<AccountPage />);
    fireEvent.change(await screen.findByLabelText(m.account.current), { target: { value: "old-password" } });
    fireEvent.change(screen.getByLabelText(m.account.next), { target: { value: "short" } });
    fireEvent.click(screen.getByRole("button", { name: m.account.changePassword }));
    expect(await screen.findByText(m.account.passwordShort)).toBeDefined();
    expect(sent("POST")).toEqual([]);

    fireEvent.change(screen.getByLabelText(m.account.next), { target: { value: "new-password" } });
    fireEvent.click(screen.getByRole("button", { name: m.account.changePassword }));
    expect(await screen.findByText(m.account.passwordDone)).toBeDefined();
    expect(sent("POST")).toEqual([
      [
        "/api/v1/me/account/password",
        { currentPassword: "old-password", newPassword: "new-password", refreshToken: "r1" },
      ],
    ]);
    expect((screen.getByLabelText(m.account.current) as HTMLInputElement).value).toBe("");
  });

  it("saysWhenTheCurrentPasswordIsWrongOrThereWereTooManyTries", async () => {
    answers.set("GET /api/v1/me/account", () => ({ name: "Meena", email: "meena@example.in" }));
    answers.set("POST /api/v1/me/account/password", () => {
      throw new ApiError(400, null);
    });
    open(<AccountPage />);
    fireEvent.change(await screen.findByLabelText(m.account.current), { target: { value: "wrong-one" } });
    fireEvent.change(screen.getByLabelText(m.account.next), { target: { value: "new-password" } });
    fireEvent.click(screen.getByRole("button", { name: m.account.changePassword }));
    expect((await screen.findByRole("alert")).textContent).toContain(m.account.passwordWrong);

    answers.set("POST /api/v1/me/account/password", () => {
      throw new ApiError(429, null);
    });
    fireEvent.click(screen.getByRole("button", { name: m.account.changePassword }));
    await waitFor(() => expect(screen.getByRole("alert").textContent).toContain(m.account.tooMany));
  });
});

describe("saved addresses", () => {
  it("listsAddsChangesAndDeletes", async () => {
    answers.set("GET /api/v1/me/addresses", () => [address(1, "घर", "12 Arera Colony, Bhopal")]);
    answers.set("POST /api/v1/me/addresses", (body) => ({ ...address(2, "", ""), ...(body as object) }));
    answers.set("PUT /api/v1/me/addresses/1", (body) => ({ ...address(1, "", ""), ...(body as object) }));
    answers.set("DELETE /api/v1/me/addresses/2", () => undefined);
    open(<AddressesPage />);
    expect(await screen.findByText("12 Arera Colony, Bhopal")).toBeDefined();
    expect(screen.getByText(fill(m.addresses.count, { count: 1 }))).toBeDefined();

    fireEvent.click(screen.getByRole("button", { name: m.addresses.add }));
    const form = screen.getByRole("region", { name: m.addresses.add });
    fireEvent.change(within(form).getByLabelText(m.addresses.label), { target: { value: "other" } });
    fireEvent.change(within(form).getByLabelText(m.addresses.labelCustom), { target: { value: "माँ का घर" } });
    fireEvent.change(within(form).getByLabelText(m.addresses.text), { target: { value: "5 MP Nagar, Bhopal" } });
    fireEvent.change(within(form).getByLabelText(m.addresses.pincode), { target: { value: "4620" } });
    fireEvent.click(within(form).getByRole("button", { name: m.addresses.save }));
    expect(await within(form).findByText(m.addresses.pincodeInvalid)).toBeDefined();
    fireEvent.change(within(form).getByLabelText(m.addresses.pincode), { target: { value: "462011" } });
    fireEvent.click(within(form).getByRole("button", { name: m.addresses.save }));
    expect(await screen.findByText("माँ का घर")).toBeDefined();
    expect(sent("POST")).toEqual([
      ["/api/v1/me/addresses", { label: "माँ का घर", addressText: "5 MP Nagar, Bhopal", pincode: "462011" }],
    ]);

    fireEvent.click(screen.getAllByRole("button", { name: m.addresses.edit })[0]);
    fireEvent.change(screen.getByLabelText(m.addresses.text), { target: { value: "14 Arera Colony, Bhopal" } });
    fireEvent.click(screen.getByRole("button", { name: m.addresses.save }));
    expect(await screen.findByText("14 Arera Colony, Bhopal")).toBeDefined();
    expect(sent("PUT")[0]).toEqual([
      "/api/v1/me/addresses/1",
      { label: "घर", addressText: "14 Arera Colony, Bhopal", pincode: "462016" },
    ]);

    fireEvent.click(screen.getAllByRole("button", { name: m.addresses.delete })[1]);
    fireEvent.click(screen.getByRole("button", { name: m.addresses.yesDelete }));
    await waitFor(() => expect(screen.queryByText("माँ का घर")).toBeNull());
    expect(screen.getByText(m.addresses.deleted)).toBeDefined();
  });

  it("offersNoSixth", async () => {
    answers.set("GET /api/v1/me/addresses", () => [1, 2, 3, 4, 5].map((n) => address(n, `Place ${n}`, `${n} Road`)));
    open(<AddressesPage />);
    expect(await screen.findByText(m.addresses.full)).toBeDefined();
    expect(screen.queryByRole("button", { name: m.addresses.add })).toBeNull();
  });

  it("saysWhenThereAreNoneOrTheyCannotBeRead", async () => {
    answers.set("GET /api/v1/me/addresses", () => []);
    open(<AddressesPage />);
    expect(await screen.findByText(m.addresses.empty)).toBeDefined();
    cleanup();
    answers.set("GET /api/v1/me/addresses", () => {
      throw new ApiError(500, null);
    });
    open(<AddressesPage />);
    expect((await screen.findByRole("alert")).textContent).toContain(m.addresses.failed);
  });
});

describe("booking with a saved address", () => {
  function worker() {
    answers.set("GET /api/v1/workers/5", () => ({ id: 5, name: "Ravi", pincode: "462001", dailyRate: 700, available: true }));
    answers.set("GET /api/v1/workers/5/skills", () => [
      { id: 50, workerId: 5, workerName: "Ravi", workerPincode: "462001", skillId: 3, skillName: "Electrician",
        skillCategory: "Electrical", experienceYears: 6, workerAvailable: true },
    ]);
    answers.set("POST /api/v1/bookings", (body) => ({ ...booking(70, "PENDING"), ...(body as object) }));
  }

  it("fillsTheAddressFromASavedOneAndBooksWithThatCopy", async () => {
    worker();
    answers.set("GET /api/v1/me/addresses", () => [address(1, "घर", "12 Arera Colony, Bhopal")]);
    open(<BookPage />, "worker=5&skill=3");
    fireEvent.change(await screen.findByLabelText(m.picker.use), { target: { value: "1" } });
    expect((screen.getByLabelText(hi.customer.book.address) as HTMLTextAreaElement).value).toBe(
      "12 Arera Colony, Bhopal",
    );
    fireEvent.change(screen.getByLabelText(hi.customer.book.date), { target: { value: "2027-01-20" } });
    fireEvent.click(screen.getByRole("button", { name: fill(hi.customer.book.submit, { name: "Ravi" }) }));
    await screen.findByText(fill(hi.customer.book.done, { name: "Ravi" }));
    expect((sent("POST", "/api/v1/bookings")[0][1] as { address: string }).address).toBe("12 Arera Colony, Bhopal");
    // Already saved: nothing to offer.
    expect(screen.queryByRole("button", { name: m.picker.save })).toBeNull();
  });

  it("offersToSaveATypedAddressAfterBooking", async () => {
    worker();
    answers.set("GET /api/v1/me/addresses", () => []);
    answers.set("POST /api/v1/me/addresses", (body) => ({ ...address(3, "", ""), ...(body as object) }));
    open(<BookPage />, "worker=5&skill=3");
    await screen.findByLabelText(hi.customer.book.address);
    // No saved address: no picker.
    expect(screen.queryByLabelText(m.picker.use)).toBeNull();
    fireEvent.change(screen.getByLabelText(hi.customer.book.address), { target: { value: "9 Shop Lane, Bhopal" } });
    fireEvent.change(screen.getByLabelText(hi.customer.book.date), { target: { value: "2027-01-20" } });
    fireEvent.click(screen.getByRole("button", { name: fill(hi.customer.book.submit, { name: "Ravi" }) }));
    fireEvent.change(await screen.findByLabelText(m.addresses.pincode), { target: { value: "462001" } });
    fireEvent.click(screen.getByRole("button", { name: m.picker.save }));
    expect(await screen.findByText(m.picker.saved)).toBeDefined();
    expect(sent("POST", "/api/v1/me/addresses")).toEqual([
      ["/api/v1/me/addresses", { label: m.addresses.labelHome, addressText: "9 Shop Lane, Bhopal", pincode: "462001" }],
    ]);
  });
});

describe("the bookings list", () => {
  it("offersBookAgainOnAFinishedBookingAndAReportOnEach", async () => {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({
      content: [booking(1, "COMPLETED"), booking(2, "PENDING"), booking(3, "CANCELLED")],
    }));
    answers.set("GET /api/v1/reviews/worker/101?size=50", () => ({ content: [] }));
    open(<BookingsPage />);
    const again = await screen.findAllByRole("link", { name: m.links.bookAgain });
    expect(again.map((link) => link.getAttribute("href"))).toEqual([
      "/customer/book/?worker=101&skill=3",
      "/customer/book/?worker=103&skill=3",
    ]);
    expect(screen.getAllByRole("link", { name: m.links.report }).map((link) => link.getAttribute("href"))).toEqual([
      "/customer/help/?booking=1#report",
      "/customer/help/?booking=2#report",
      "/customer/help/?booking=3#report",
    ]);
  });
});

describe("help", () => {
  function lists(mine: MyProblem[] = []) {
    answers.set("GET /api/v1/bookings/customer/41?size=50", () => ({ content: [booking(7, "COMPLETED")] }));
    answers.set("GET /api/v1/me/problems", () => mine);
  }

  it("answersTheCommonQuestions", async () => {
    lists();
    open(<HelpPage />);
    for (const key of ["book", "pay", "talk", "cancel", "mentor", "ratings", "wrong"] as const) {
      expect(screen.getByText(m.help.faq[key].q)).toBeDefined();
      expect(screen.getByText(m.help.faq[key].a)).toBeDefined();
    }
    expect(await screen.findByText(m.report.mineEmpty)).toBeDefined();
  });

  it("reportsAProblemAboutTheBookingItWasOpenedFor", async () => {
    lists([problem(4, { status: "RESOLVED" })]);
    answers.set("POST /api/v1/me/problems", (body) => ({ ...problem(9), ...(body as object) }));
    open(<HelpPage />, "booking=7");
    expect(await screen.findByText(m.report.status.RESOLVED)).toBeDefined();
    expect((screen.getByLabelText(m.report.booking) as HTMLSelectElement).value).toBe("7");

    fireEvent.click(screen.getByRole("button", { name: m.report.submit }));
    expect(await screen.findByText(m.report.categoryRequired)).toBeDefined();
    fireEvent.change(screen.getByLabelText(m.report.category), { target: { value: "NO_SHOW" } });
    fireEvent.change(screen.getByLabelText(m.report.description), { target: { value: "too short" } });
    fireEvent.click(screen.getByRole("button", { name: m.report.submit }));
    expect(await screen.findByText(m.report.descriptionInvalid)).toBeDefined();
    expect(sent("POST")).toEqual([]);

    fireEvent.change(screen.getByLabelText(m.report.description), { target: { value: " He did not come at all. " } });
    fireEvent.click(screen.getByRole("button", { name: m.report.submit }));
    expect(await screen.findByText(m.report.sent)).toBeDefined();
    expect(sent("POST")).toEqual([
      ["/api/v1/me/problems", { bookingId: 7, category: "NO_SHOW", description: "He did not come at all." }],
    ]);
    expect(screen.getByText("He did not come at all.")).toBeDefined();
    expect(screen.getByText(fill(m.report.about, { id: 7 }))).toBeDefined();
  });

  it("keepsTheTextWhenSendingFails", async () => {
    lists();
    answers.set("POST /api/v1/me/problems", () => {
      throw new ApiError(429, null);
    });
    open(<HelpPage />);
    fireEvent.change(await screen.findByLabelText(m.report.category), { target: { value: "APP" } });
    fireEvent.change(screen.getByLabelText(m.report.description), { target: { value: "The app would not open." } });
    fireEvent.click(screen.getByRole("button", { name: m.report.submit }));
    expect((await screen.findByRole("alert")).textContent).toContain(m.report.tooMany);
    expect((screen.getByLabelText(m.report.description) as HTMLTextAreaElement).value).toBe("The app would not open.");
  });
});

describe("the admin's problem list", () => {
  const admin = { userId: 1, role: "ADMIN", name: "Admin", refreshToken: "r0" };
  const row = (id: number, more: Partial<AdminProblem> = {}): AdminProblem => ({
    ...problem(id),
    customerName: "Meena",
    workerName: "Ravi",
    skillName: "Electrician",
    bookingId: 7,
    ...more,
  });

  it("filtersByStatusAndMovesOne", async () => {
    state.session = admin;
    answers.set("GET /api/v1/admin/problems?status=OPEN", () => [row(1)]);
    answers.set("GET /api/v1/admin/problems", () => [row(1), row(2, { status: "RESOLVED", bookingId: null })]);
    answers.set("PATCH /api/v1/admin/problems/1", (body) => row(1, body as Partial<AdminProblem>));
    open(<AdminProblemsPage />);
    expect(
      await screen.findByText(fill(m.admin.bookingWith, { id: 7, worker: "Ravi", trade: "Electrician" }), {
        exact: false,
      }),
    ).toBeDefined();
    expect(screen.getByText(fill(m.admin.from, { name: "Meena" }), { exact: false })).toBeDefined();

    fireEvent.change(screen.getByLabelText(m.admin.move), { target: { value: "REVIEWING" } });
    expect(await screen.findByText(m.admin.moved)).toBeDefined();
    expect(sent("PATCH")).toEqual([["/api/v1/admin/problems/1", { status: "REVIEWING" }]]);

    fireEvent.click(screen.getByRole("button", { name: m.admin.all }));
    expect(await screen.findByText(m.admin.noBooking, { exact: false })).toBeDefined();
    expect(screen.getAllByRole("listitem")).toHaveLength(2);
  });

  it("saysWhenTheListIsEmptyOrCannotBeRead", async () => {
    state.session = admin;
    answers.set("GET /api/v1/admin/problems?status=OPEN", () => []);
    open(<AdminProblemsPage />);
    expect(await screen.findByText(m.admin.empty)).toBeDefined();
    answers.set("GET /api/v1/admin/problems?status=REVIEWING", () => {
      throw new ApiError(500, null);
    });
    fireEvent.click(screen.getByRole("button", { name: m.report.status.REVIEWING }));
    expect((await screen.findByRole("alert")).textContent).toContain(m.admin.failed);
  });
});
