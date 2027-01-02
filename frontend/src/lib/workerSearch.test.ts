import { describe, expect, it } from "vitest";
import { findHref } from "./customerHome";
import {
  findAddress,
  findQuery,
  initials,
  NO_FILTERS,
  readFindParams,
  readWhere,
  widerWhere,
  type Filters,
} from "./workerSearch";

const skills = [
  { id: 3, name: "Electrician" },
  { id: 4, name: "Plumber" },
];
const read = (query: string) => readFindParams(new URLSearchParams(query), skills);

describe("reading the address", () => {
  it("readsTheSkillIdAndPincodeAsBefore", () => {
    expect(read("skill=3&pincode=462001")).toEqual({
      ...NO_FILTERS,
      skillId: 3,
      where: { kind: "pincode", pincode: "462001" },
    });
  });

  it("findsTheTradeByNameWhenTheHomeDidNotKnowItsId", () => {
    expect(read("trade=plumber").skillId).toBe(4);
    expect(read("skill=3&trade=Plumber").skillId).toBe(3);
    expect(read("trade=Tiler").skillId).toBeUndefined();
  });

  it("readsAnAreaAsWordsOrAsAPincodesFirstDigits", () => {
    expect(read("area=Arera Colony").where).toEqual({ kind: "area", area: "Arera Colony" });
    expect(read("area=462").where).toEqual({ kind: "prefix", prefix: "462" });
    expect(read("area=462001").where).toEqual({ kind: "pincode", pincode: "462001" });
  });

  it("takesWhatTheHomeLinksTo", () => {
    for (const [href, expected] of [
      [findHref({ skillId: 3, trade: "Electrician", pincode: "462001" }), { skillId: 3, pincode: "462001" }],
      [findHref({ trade: "Plumber", area: "Kolar Road" }), { skillId: 4, area: "Kolar Road" }],
      [findHref({ pincode: "462016" }), { pincode: "462016" }],
    ] as const) {
      const filters = read(href.split("?")[1]);
      expect(filters.skillId).toBe("skillId" in expected ? expected.skillId : undefined);
      expect(filters.where).toEqual(
        "area" in expected ? { kind: "area", area: expected.area } : { kind: "pincode", pincode: expected.pincode },
      );
    }
  });

  it("readsTheFiltersAndLeavesOutWhatItCannotRead", () => {
    expect(read("minRate=300&maxRate=900&minRating=4&verified=1&sort=PRICE_LOW")).toEqual({
      ...NO_FILTERS,
      minRate: 300,
      maxRate: 900,
      minRating: 4,
      verifiedOnly: true,
      sort: "PRICE_LOW",
    });
    expect(read("minRate=900&maxRate=300")).toEqual(NO_FILTERS);
    expect(read("minRate=-5&maxRate=99999&minRating=2&sort=CHEAPEST&pincode=12")).toEqual(NO_FILTERS);
  });
});

describe("the query", () => {
  const all: Filters = {
    skillId: 3,
    where: { kind: "pincode", pincode: "462001" },
    minRate: 300,
    maxRate: 900,
    minRating: 3,
    verifiedOnly: true,
    sort: "MOST_VERIFIED",
  };

  it("sendsEveryFilterToTheServer", () => {
    expect(findQuery(all)).toBe(
      "skillId=3&pincode=462001&minRate=300&maxRate=900&minRating=3&verifiedOnly=true&sort=MOST_VERIFIED",
    );
    expect(findQuery(NO_FILTERS)).toBe("sort=BEST_RATED");
    expect(findQuery(NO_FILTERS, 2)).toBe("sort=BEST_RATED&page=2");
  });

  it("sendsAPrefixOrAPlaceAsTheArea", () => {
    expect(findQuery({ ...NO_FILTERS, where: { kind: "prefix", prefix: "462" } })).toBe("area=462&sort=BEST_RATED");
    expect(findQuery({ ...NO_FILTERS, where: { kind: "area", area: "Arera Colony" } })).toBe(
      "area=Arera+Colony&sort=BEST_RATED",
    );
  });

  it("keepsTheSearchInTheAddressSoItReadsBackTheSame", () => {
    expect(findAddress(all)).toBe(
      "/customer/?skill=3&pincode=462001&minRate=300&maxRate=900&minRating=3&verified=1&sort=MOST_VERIFIED",
    );
    expect(findAddress(NO_FILTERS)).toBe("/customer/");
    expect(read(findAddress(all).split("?")[1])).toEqual(all);
  });
});

describe("the place box", () => {
  it("knowsAPincodeItsFirstDigitsAPlaceAndAnywhere", () => {
    expect(readWhere(" 462 001 ")).toEqual({ kind: "pincode", pincode: "462001" });
    expect(readWhere("4620")).toEqual({ kind: "prefix", prefix: "4620" });
    expect(readWhere("")).toEqual({ kind: "anywhere" });
    expect(readWhere("अरेरा कॉलोनी")).toEqual({ kind: "area", area: "अरेरा कॉलोनी" });
    expect(readWhere("46")).toEqual({ kind: "invalid", problem: "pincodeDigits" });
    expect(readWhere("4620011")).toEqual({ kind: "invalid", problem: "pincodeDigits" });
    expect(readWhere("a")).toEqual({ kind: "invalid", problem: "areaShort" });
    expect(readWhere("50% off")).toEqual({ kind: "invalid", problem: "areaLetters" });
  });

  it("widensToNearbyPincodesThenEverywhere", () => {
    expect(widerWhere({ kind: "pincode", pincode: "462001" })).toEqual({ kind: "prefix", prefix: "462" });
    expect(widerWhere({ kind: "prefix", prefix: "4620" })).toEqual({ kind: "prefix", prefix: "462" });
    expect(widerWhere({ kind: "prefix", prefix: "462" })).toBeNull();
    expect(widerWhere({ kind: "area", area: "Kolar" })).toEqual({ kind: "anywhere" });
    expect(widerWhere({ kind: "anywhere" })).toBeNull();
  });
});

it("initialsAreTheFirstLettersOfTheFirstAndLastNames", () => {
  expect(initials("Ravi Kumar")).toBe("RK");
  expect(initials("sita")).toBe("S");
  expect(initials("रवि प्रसाद वर्मा")).toBe("रव");
  expect(initials("  ")).toBe("?");
});
