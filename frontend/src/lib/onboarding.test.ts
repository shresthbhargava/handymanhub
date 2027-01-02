// @vitest-environment jsdom
import { afterEach, describe, expect, it } from "vitest";
import { ApiError } from "./api/errors";
import {
  clearPendingListing,
  isDailyRate,
  listingStep,
  nameMatches,
  PENDING_LISTING_KEY,
  problemsFrom,
  readPendingListing,
  savePendingListing,
} from "./onboarding";

const wanted = { name: "Ramesh Kumar", phone: "9876543210", dailyRate: 650 };
const listing = { id: 7, ...wanted };

describe("listingStep", () => {
  it("createsWhenThereIsNoListing", () => expect(listingStep(null, false, wanted)).toBe("create"));
  it("reusesAnUnchangedListing", () => expect(listingStep(listing, false, wanted)).toBe("reuse"));
  it("updatesWhenTheNamePhoneOrRateChanged", () => {
    for (const change of [{ name: "Ramesh K" }, { phone: "9876543211" }, { dailyRate: 700 }]) {
      expect(listingStep(listing, false, { ...wanted, ...change })).toBe("update");
    }
  });
  // The account was made but its answer was lost: the listing is somebody's now.
  it("neverTouchesAListingThatAlreadyHasAnAccount", () => {
    expect(listingStep(listing, true, { ...wanted, phone: "9876543211" })).toBe("done");
  });
});

describe("pendingListing", () => {
  afterEach(() => sessionStorage.clear());

  it("keepsOnlyTheListingId", () => {
    expect(readPendingListing()).toBeNull();
    savePendingListing(7);
    expect(JSON.parse(sessionStorage.getItem(PENDING_LISTING_KEY)!)).toEqual({ listingId: 7 });
    expect(PENDING_LISTING_KEY).toBe("hunarsetu.pendingListing");
    expect(readPendingListing()).toBe(7);
    clearPendingListing();
    expect(readPendingListing()).toBeNull();
  });

  it("ignoresRubbish", () => {
    for (const rubbish of ["{", "null", '{"listingId":"7"}']) {
      sessionStorage.setItem(PENDING_LISTING_KEY, rubbish);
      expect(readPendingListing(), rubbish).toBeNull();
    }
  });
});

describe("nameMatches", () => {
  it("ignoresOnlyTheSpaceAroundTheName", () => {
    expect(nameMatches("  Ramesh Kumar ", "Ramesh Kumar")).toBe(true);
    expect(nameMatches("रमेश", "रमेश ")).toBe(true);
  });
  it("isExactOtherwise", () => {
    for (const typed of ["", "ramesh kumar", "Ramesh  Kumar", "Ramesh", "Ramesh Kumar."]) {
      expect(nameMatches(typed, "Ramesh Kumar"), typed).toBe(false);
    }
  });
  it("neverMatchesABlankName", () => expect(nameMatches("", " ")).toBe(false));
});

describe("problemsFrom", () => {
  const error = (status: number, body: object) => problemsFrom(new ApiError(status, body));

  it("namesTheFieldsTheServerRejected", () => {
    expect(error(400, { fieldErrors: { phone: "x", "consent.method": "y", odd: "z" } })).toEqual([
      "phone",
      "method",
      "invalid",
    ]);
  });
  it("reportsEachProblemOnce", () => {
    expect(error(400, { fieldErrors: { odd: "x", other: "y" } })).toEqual(["invalid"]);
  });
  it("knowsTheServersMessages", () => {
    expect(error(409, { message: "Phone already registered" })).toEqual(["phoneTaken"]);
    expect(error(409, { message: "Phone already registered: 9876543210" })).toEqual(["listingPhoneTaken"]);
    expect(error(400, { message: "Consent version must be consent-v2" })).toEqual(["consentStale"]);
    expect(error(400, { message: "Trade not found: 3" })).toEqual(["tradeId"]);
    expect(error(400, { message: "Mentor profile not found: 3" })).toEqual(["supervisor"]);
  });
  // ShowableText.NAME_PROBLEM on the server: a tab or an invisible character.
  it("saysWhenTheNameHasACharacterThatCannotBeShown", () => {
    const message =
      "Name has a character that cannot be shown (such as a tab, a line break or an invisible character); type it again";
    expect(error(400, { message })).toEqual(["nameCharacters"]);
  });
  it("fallsBackByStatus", () => {
    expect(error(400, { message: "Something else" })).toEqual(["invalid"]);
    expect(error(409, { message: "Worker already has active consent" })).toEqual(["conflict"]);
    expect(error(403, {})).toEqual(["forbidden"]);
    expect(error(404, {})).toEqual(["notFound"]);
    expect(error(500, {})).toEqual(["network"]);
    expect(problemsFrom(new TypeError("Failed to fetch"))).toEqual(["network"]);
  });
});

describe("isDailyRate", () => {
  it("takesOneHundredToTwentyThousandRupeesInPaiseAtMost", () => {
    for (const ok of ["100", "650", "750.5", "750.50", "20000"]) expect(isDailyRate(ok), ok).toBe(true);
    for (const refused of ["", "0", "99.99", "20000.01", "25000", "-500", "500.123", "5e3", " 500", "abc"]) {
      expect(isDailyRate(refused), refused).toBe(false);
    }
  });
});
