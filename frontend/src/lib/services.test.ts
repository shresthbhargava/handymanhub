import { afterEach, describe, expect, it, vi } from "vitest";
import { ROLE_HOME } from "./services";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn() }) }));

afterEach(() => {
  vi.unstubAllEnvs();
});

describe("ROLE_HOME", () => {
  // On the pilot the customer's home is the homepage, which says booking opens later.
  it("sendsCustomersToTheirScreensOnlyWhenTheMarketplaceIsOpen", () => {
    expect(ROLE_HOME.CUSTOMER).toBe("/");
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "false");
    expect(ROLE_HOME.CUSTOMER).toBe("/");
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    expect(ROLE_HOME.CUSTOMER).toBe("/customer/home/");
    expect(ROLE_HOME.WORKER).toBe("/worker/");
  });
});
