import type { ApiClient } from "./client";
import { classify } from "./errors";

/** AccountDto: the customer's own. */
export type Account = { name: string; email: string };

/** AddressResponseDto. */
export type SavedAddress = {
  id: number;
  label: string;
  addressText: string;
  pincode: string;
  createdAt: string;
  updatedAt: string;
};

export type NewAddress = { label: string; addressText: string; pincode: string };

export const PROBLEM_CATEGORIES = ["NO_SHOW", "QUALITY", "BEHAVIOUR", "PAYMENT", "APP", "OTHER"] as const;
export type ProblemCategory = (typeof PROBLEM_CATEGORIES)[number];
export const PROBLEM_STATUSES = ["OPEN", "REVIEWING", "RESOLVED"] as const;
export type ProblemStatus = (typeof PROBLEM_STATUSES)[number];

/** MyProblemReportDto. */
export type MyProblem = {
  id: number;
  bookingId: number | null;
  category: ProblemCategory;
  description: string;
  status: ProblemStatus;
  createdAt: string;
  updatedAt: string;
};

/** AdminProblemReportDto: names, never a phone or an email. */
export type AdminProblem = MyProblem & {
  customerName: string | null;
  workerName: string | null;
  skillName: string | null;
};

export type NewProblem = { bookingId: number | null; category: ProblemCategory; description: string };

// The server's limits (AccountService, CustomerAddressService, ProblemReportService), once trimmed.
export const NAME_MIN = 2;
export const NAME_MAX = 100;
export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 72;
export const MAX_ADDRESSES = 5;
export const LABEL_MAX = 40;
export const ADDRESS_MIN = 5;
export const ADDRESS_MAX = 300;
export const PROBLEM_MIN = 10;
export const PROBLEM_MAX = 1000;

export const isName = (value: string) => value.trim().length >= NAME_MIN && value.trim().length <= NAME_MAX;
export const isLabel = (value: string) => value.trim().length >= 1 && value.trim().length <= LABEL_MAX;
export const isAddressText = (value: string) =>
  value.trim().length >= ADDRESS_MIN && value.trim().length <= ADDRESS_MAX;
// As the server reads one: six digits, not starting with 0.
export const isPinCode = (value: string) => /^[1-9]\d{5}$/.test(value.trim());
export const isProblemText = (value: string) =>
  value.trim().length >= PROBLEM_MIN && value.trim().length <= PROBLEM_MAX;

/** Why a write failed: no network, too many tries, refused as invalid, a 409, or anything else. */
export type Failure = "offline" | "tooMany" | "invalid" | "conflict" | "failed";

export function failureOf(e: unknown): Failure {
  if (classify(e) === "network") return "offline";
  const status = (e as { status?: number }).status;
  if (status === 429) return "tooMany";
  if (status === 400) return "invalid";
  if (status === 409) return "conflict";
  return "failed";
}

// Online only: a request that hangs fails like no network. Nothing is kept on the phone.
const TIMEOUT_MS = 30_000;

/** The customer's own account, addresses and reports, sent only with this user's token. */
export function accountApi(api: ApiClient, userId: number) {
  const opts = { asUser: userId, timeoutMs: TIMEOUT_MS };
  const call = <T>(method: string, path: string, body?: unknown) => api.request<T>(method, path, body, opts);
  return {
    account: () => call<Account>("GET", "/api/v1/me/account"),
    rename: (name: string) => call<Account>("PUT", "/api/v1/me/account/name", { name }),
    /** refreshToken keeps this phone signed in; every other session ends. */
    changePassword: (currentPassword: string, newPassword: string, refreshToken: string | undefined) =>
      call<void>("POST", "/api/v1/me/account/password", { currentPassword, newPassword, refreshToken }),
    addresses: () => call<SavedAddress[]>("GET", "/api/v1/me/addresses"),
    saveAddress: (address: NewAddress) => call<SavedAddress>("POST", "/api/v1/me/addresses", address),
    updateAddress: (id: number, address: NewAddress) =>
      call<SavedAddress>("PUT", `/api/v1/me/addresses/${id}`, address),
    deleteAddress: (id: number) => call<void>("DELETE", `/api/v1/me/addresses/${id}`),
    problems: () => call<MyProblem[]>("GET", "/api/v1/me/problems"),
    report: (problem: NewProblem) => call<MyProblem>("POST", "/api/v1/me/problems", problem),
  };
}

export type AccountApi = ReturnType<typeof accountApi>;

/** The admin's list of reports, and moving one. */
export function adminProblemsApi(api: ApiClient, userId: number) {
  const opts = { asUser: userId, timeoutMs: TIMEOUT_MS };
  return {
    list: (status: ProblemStatus | null) =>
      api.request<AdminProblem[]>("GET", `/api/v1/admin/problems${status ? `?status=${status}` : ""}`, undefined, opts),
    move: (id: number, status: ProblemStatus) =>
      api.request<AdminProblem>("PATCH", `/api/v1/admin/problems/${id}`, { status }, opts),
  };
}
