import { afterEach, describe, expect, it, vi } from "vitest";
import {
  CUSTOMER_FIND,
  CUSTOMER_HOME,
  HOME_TRADES,
  POPULAR_JOBS,
  findHref,
  readArea,
  skillIdFor,
} from "./customerHome";
import { ROLE_HOME } from "./services";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn() }) }));

afterEach(() => {
  vi.unstubAllEnvs();
});

describe("readArea", () => {
  it("takesSixDigitsAsAPincode", () => {
    expect(readArea("462001")).toEqual({ kind: "pincode", pincode: "462001" });
    expect(readArea("  462 001 ")).toEqual({ kind: "pincode", pincode: "462001" });
  });

  it("refusesDigitsThatAreNotSix", () => {
    expect(readArea("46200")).toEqual({ kind: "invalid", problem: "pincodeDigits" });
    expect(readArea("4620011")).toEqual({ kind: "invalid", problem: "pincodeDigits" });
  });

  it("takesWordsAsAnArea", () => {
    expect(readArea("  Arera Colony ")).toEqual({ kind: "area", area: "Arera Colony" });
    expect(readArea("अरेरा कॉलोनी")).toEqual({ kind: "area", area: "अरेरा कॉलोनी" });
    expect(readArea("Sector 5")).toEqual({ kind: "area", area: "Sector 5" });
  });

  it("asksForSomethingWhenEmptyOrTooShort", () => {
    expect(readArea("")).toEqual({ kind: "invalid", problem: "empty" });
    expect(readArea("   ")).toEqual({ kind: "invalid", problem: "empty" });
    expect(readArea("a")).toEqual({ kind: "invalid", problem: "empty" });
  });
});

describe("findHref", () => {
  it("usesTheParamsTheFindScreenReads", () => {
    expect(findHref({ skillId: 3, pincode: "462001" })).toBe(`${CUSTOMER_FIND}?skill=3&pincode=462001`);
    expect(findHref({ pincode: "462001" })).toBe(`${CUSTOMER_FIND}?pincode=462001`);
    expect(findHref({})).toBe(CUSTOMER_FIND);
  });

  it("carriesTheTradeNameAndAreaForTheFindScreenToPickUp", () => {
    expect(findHref({ trade: "Electrician", area: "Arera Colony" })).toBe(
      `${CUSTOMER_FIND}?trade=Electrician&area=Arera+Colony`,
    );
    expect(findHref({ skillId: 8, trade: "Carpenter" })).toBe(`${CUSTOMER_FIND}?skill=8&trade=Carpenter`);
  });
});

describe("the catalogue on the home", () => {
  const skills = [
    { id: 1, name: "Electrician" },
    { id: 3, name: "plumber " },
    { id: 7, name: "Painter" },
  ];

  it("findsTheSkillByItsNameWhateverTheCase", () => {
    expect(skillIdFor(skills, "Electrician")).toBe(1);
    expect(skillIdFor(skills, "Plumber")).toBe(3);
    expect(skillIdFor(skills, "Mason")).toBeUndefined();
    expect(skillIdFor(null, "Electrician")).toBeUndefined();
  });

  it("offersTheFiveTradesOfTheSkillsList", () => {
    expect(HOME_TRADES.map(({ skill }) => skill)).toEqual(["Electrician", "Plumber", "Mason", "Carpenter", "Painter"]);
  });

  it("offersFourToSixPopularJobsEachOfAHomeTrade", () => {
    expect(POPULAR_JOBS.length).toBeGreaterThanOrEqual(4);
    expect(POPULAR_JOBS.length).toBeLessThanOrEqual(6);
    const trades = new Set(HOME_TRADES.map(({ key }) => key));
    for (const job of POPULAR_JOBS) expect(trades.has(job.trade), job.key).toBe(true);
  });
});

describe("the customer's home", () => {
  it("isTheServicesHomeOnlyWhenTheMarketplaceIsOpen", () => {
    expect(CUSTOMER_HOME).toBe("/customer/home/");
    expect(ROLE_HOME.CUSTOMER).toBe("/");
    vi.stubEnv("NEXT_PUBLIC_MARKETPLACE_ENABLED", "true");
    expect(ROLE_HOME.CUSTOMER).toBe(CUSTOMER_HOME);
  });
});
