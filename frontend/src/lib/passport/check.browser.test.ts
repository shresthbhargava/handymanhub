// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { browserCanVerify, checkPassport } from "./check";
import { golden } from "./testTokens";

const KEYS = { keys: [{ kid: golden.kid, kty: "OKP", crv: "Ed25519", x: golden.publicKeyRaw, notAfter: null }] };

function secureContext(value: boolean) {
  Object.defineProperty(window, "isSecureContext", { configurable: true, value });
}

afterEach(() => {
  vi.unstubAllGlobals();
  secureContext(false);
});

describe("browserCanVerify", () => {
  it("isTrueInASecureContextWithWebCrypto", () => {
    secureContext(true);
    expect(browserCanVerify()).toBe(true);
  });

  it("isFalseOutsideASecureContext", () => {
    secureContext(false);
    expect(browserCanVerify()).toBe(false);
  });

  it("isFalseWithoutCryptoSubtle", () => {
    secureContext(true);
    vi.stubGlobal("crypto", {});
    expect(browserCanVerify()).toBe(false);
  });
});

describe("checkPassport without WebCrypto", () => {
  it("cryptoThatFailsToRunIsThisBrowserCannotCheckNeverNotGenuine", async () => {
    vi.stubGlobal("crypto", {});
    const outcome = await checkPassport(golden.token, {
      apiBase: "https://api.example.test",
      fetch: (async () => Response.json(KEYS)) as typeof fetch,
      storage: null,
      now: () => 1_800_000_000_000,
      // As if the up-front check had been fooled: the crypto itself fails.
      canVerify: () => true,
    });

    expect(outcome).toEqual({ state: "browser" });
  });
});
