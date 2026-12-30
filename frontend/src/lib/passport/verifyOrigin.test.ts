import { describe, expect, it } from "vitest";
import { passportLink, requireVerifyOrigin } from "./verifyOrigin";

const REMOTE = "https://api.example.org";
const VERIFY = "https://hunarsetu.example.org";

describe("requireVerifyOrigin", () => {
  it("refusesABuildForARemoteApiWithoutTheVerifyOriginNamingIt", () => {
    expect(() => requireVerifyOrigin({ NEXT_PUBLIC_API_BASE_URL: REMOTE })).toThrow(
      /NEXT_PUBLIC_VERIFY_ORIGIN.*https:\/\//,
    );
    expect(() => requireVerifyOrigin({ NEXT_PUBLIC_API_BASE_URL: REMOTE, NEXT_PUBLIC_VERIFY_ORIGIN: "" })).toThrow();
  });

  it("refusesVercelsProductionBuildWithoutItWhateverTheApi", () => {
    expect(() => requireVerifyOrigin({ VERCEL_ENV: "production" })).toThrow();
  });

  it("letsALocalBuildGoWithoutIt", () => {
    expect(() => requireVerifyOrigin({})).not.toThrow();
    expect(() => requireVerifyOrigin({ NEXT_PUBLIC_API_BASE_URL: "http://localhost:8081" })).not.toThrow();
    expect(() => requireVerifyOrigin({ NEXT_PUBLIC_API_BASE_URL: "http://127.0.0.1:8081" })).not.toThrow();
  });

  it("acceptsABuildThatHasIt", () => {
    expect(() =>
      requireVerifyOrigin({ NEXT_PUBLIC_API_BASE_URL: REMOTE, NEXT_PUBLIC_VERIFY_ORIGIN: VERIFY, VERCEL_ENV: "production" }),
    ).not.toThrow();
  });

  // A path, query or typo would put every passport link somewhere else.
  it("refusesAValueThatIsNotJustAnOrigin", () => {
    for (const bad of ["hunarsetu.example.org", `${VERIFY}/app`, `${VERIFY}/?x=1`, `${VERIFY}#a`, "ftp://example.org"]) {
      expect(() => requireVerifyOrigin({ NEXT_PUBLIC_VERIFY_ORIGIN: bad }), bad).toThrow(/NEXT_PUBLIC_VERIFY_ORIGIN/);
    }
    expect(() => requireVerifyOrigin({ NEXT_PUBLIC_VERIFY_ORIGIN: `${VERIFY}/` })).not.toThrow();
  });
});

describe("passportLink", () => {
  it("putsTheTokenInTheFragmentOfTheVerifyPageAtTheBuiltInOrigin", () => {
    expect(passportLink("a.b.c", VERIFY, "https://preview-123.vercel.app")).toBe(`${VERIFY}/verify/#a.b.c`);
    expect(passportLink("a.b.c", `${VERIFY}/`, "https://preview-123.vercel.app")).toBe(`${VERIFY}/verify/#a.b.c`);
  });

  // Only a local build gets this far without one: production builds refuse.
  it("usesThisPagesOriginWhenNoneIsBuiltIn", () => {
    expect(passportLink("a.b.c", undefined, "http://localhost:3000")).toBe("http://localhost:3000/verify/#a.b.c");
    expect(passportLink("a.b.c", "", "http://localhost:3000")).toBe("http://localhost:3000/verify/#a.b.c");
  });
});
