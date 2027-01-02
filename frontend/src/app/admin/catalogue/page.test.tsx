// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import CataloguePage from "./page";

const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      if (method === "PATCH") return { id: 9, name: "Wiring", ...(body as object) };
      if (path === "/api/v1/trades") return [{ id: 2, code: "ELEC", nameEn: "Electrician", nameHi: "बिजली मिस्त्री" }];
      if (path === "/api/v1/skills") return [{ id: 9, name: "Wiring", tradeId: null }];
      return [];
    }),
  },
  session: { load: vi.fn(async () => admin) },
}));
const admin = vi.hoisted(() => ({ userId: 1, role: "ADMIN", name: "Admin", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => admin,
  ROLE_HOME: { ADMIN: "/admin/" },
}));
const query = vi.hoisted(() => ({ search: "" }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => new URLSearchParams(query.search),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("@/components/AppHeader", () => ({ AppHeader: () => null }));

afterEach(() => {
  cleanup();
  query.search = "";
});

describe("admin catalogue", () => {
  it("linksASkillToATrade", async () => {
    render(<CataloguePage />, { wrapper: I18nProvider });

    const picker = await screen.findByRole<HTMLSelectElement>("combobox", { name: "Wiring" });
    expect(picker.value).toBe("");
    fireEvent.change(picker, { target: { value: "2" } });

    expect((await screen.findByText(new RegExp(hi.admin.saved.replace("{name}", "Wiring")))).textContent).toBeDefined();
    expect(picker.value).toBe("2");
    expect(services.api.request).toHaveBeenCalledWith("PATCH", "/api/v1/skills/9", { tradeId: 2 }, expect.anything());
  });

  it("opensTheTradeItIsLinkedTo", async () => {
    query.search = "trade=ELEC";
    render(<CataloguePage />, { wrapper: I18nProvider });

    const picker = await screen.findByRole<HTMLSelectElement>("combobox", { name: hi.admin.trade });
    expect(picker.value).toBe("2");
    expect(await screen.findByText(hi.admin.noTasks)).toBeDefined();
    fireEvent.change(picker, { target: { value: "" } });
    expect(picker.value).toBe("");
  });
});
