import { describe, expect, it } from "vitest";
import { b64url, golden, goldenKey, signed, signedParts, withPayload } from "./testTokens";
import { b64urlDecode, verifyPassport, type PassportKey } from "./verify";

// Before the golden passport's exp (1806537600, 2027-04-01).
const NOW = 1_800_000_000_000;
const HEADER = JSON.stringify({ alg: "EdDSA", kid: golden.kid });
const PAYLOAD = JSON.stringify(golden.payload);

const parts = (token: string) => token.split(".");

describe("b64urlDecode", () => {
  it("decodesCanonicalBase64urlWithoutPadding", () => {
    expect([...b64urlDecode("AAECAw")]).toEqual([0, 1, 2, 3]);
    expect([...b64urlDecode("-_8")]).toEqual([0xfb, 0xff]);
    expect([...b64urlDecode("")]).toEqual([]);
  });

  it("rejectsPaddingOtherAlphabetsImpossibleLengthsAndNonCanonicalTrailingBits", () => {
    for (const text of ["AAECAw==", "+/8", "AAE CAw", "A", "AAECA", "AAECAx", "-_9"]) {
      expect(() => b64urlDecode(text), text).toThrow();
    }
  });
});

describe("verifyPassport", () => {
  it("goldenTokenIsGenuineWithItsPayload", async () => {
    const result = await verifyPassport(golden.token, [goldenKey], NOW);

    expect(result).toEqual({ verdict: "genuine", payload: golden.payload });
  });

  it("goldenTokenWithAnyPartTamperedIsNotGenuine", async () => {
    const [header, payload, signature] = parts(golden.token);
    const flip = (part: string, at: number) =>
      part.slice(0, at) + (part[at] === "A" ? "B" : "A") + part.slice(at + 1);
    const tampered = [
      [header, b64url(PAYLOAD.replace('"items":12', '"items":99')), signature],
      [header, flip(payload, 10), signature],
      [header, payload, flip(signature, 5)],
      [header, payload, b64url(new Uint8Array(64))],
      [header, payload, signature.slice(0, -2)],
    ];
    for (const token of tampered) {
      expect((await verifyPassport(token.join("."), [goldenKey], NOW)).verdict, token.join(".")).toBe(
        "not_genuine",
      );
    }
  });

  it("verifiesTheReceivedBytesNotAReserialisation", async () => {
    // Same JSON values, other bytes: signed as sent, it verifies; the golden
    // signature does not cover it.
    const spaced = PAYLOAD.replace('"v":1,', '"v": 1,');
    const token = await signed(HEADER, spaced);
    expect((await verifyPassport(token, [goldenKey], NOW)).verdict).toBe("genuine");

    const [header, , signature] = parts(golden.token);
    expect((await verifyPassport(`${header}.${b64url(spaced)}.${signature}`, [goldenKey], NOW)).verdict).toBe(
      "not_genuine",
    );
  });

  it("malformedTokensAreNotGenuine", async () => {
    const [header, payload, signature] = parts(golden.token);
    for (const token of [
      "",
      "abc",
      `${header}.${payload}`,
      `${header}.${payload}.${signature}.x`,
      `${header}=.${payload}.${signature}`,
      `${header}.${payload}.${signature}==`,
      `${b64url("not json")}.${payload}.${signature}`,
    ]) {
      expect((await verifyPassport(token, [goldenKey], NOW)).verdict, token).toBe("not_genuine");
    }
  });

  it("headerMustBeExactlyAlgEdDsaAndAStringKid", async () => {
    for (const header of [
      { alg: "EdDSA", kid: golden.kid, crit: ["exp"] },
      { alg: "EdDSA", kid: golden.kid, typ: "JWT" },
      { alg: "none", kid: golden.kid },
      { alg: "ES256", kid: golden.kid },
      { alg: "EdDSA" },
      { alg: "EdDSA", kid: 7 },
      { kid: golden.kid },
      [],
    ]) {
      const token = await signed(JSON.stringify(header), PAYLOAD);
      expect((await verifyPassport(token, [goldenKey], NOW)).verdict, JSON.stringify(header)).toBe(
        "not_genuine",
      );
    }
  });

  it("unknownKidCannotBeCheckedNeverNotGenuine", async () => {
    const token = await signed(JSON.stringify({ alg: "EdDSA", kid: "someother" }), PAYLOAD);

    expect(await verifyPassport(token, [goldenKey], NOW)).toEqual({ verdict: "cannot_check", reason: "key" });
    expect(await verifyPassport(golden.token, [], NOW)).toEqual({ verdict: "cannot_check", reason: "key" });
  });

  it("retiredKeyIsTrustedUntilNotAfterAndThenCannotBeChecked", async () => {
    const notAfter = NOW / 1000;
    const retired: PassportKey = { ...goldenKey, notAfter };

    expect((await verifyPassport(golden.token, [retired], NOW)).verdict).toBe("genuine");
    expect(await verifyPassport(golden.token, [retired], NOW + 1)).toEqual({
      verdict: "cannot_check",
      reason: "key",
    });
  });

  it("aKeyThatIsNotAnEd25519KeyCannotCheck", async () => {
    for (const x of ["AAEC", "not base64url!", b64url(new Uint8Array(33)), `${golden.publicKeyRaw}=`]) {
      expect(await verifyPassport(golden.token, [{ ...goldenKey, x }], NOW), x).toEqual({
        verdict: "cannot_check",
        reason: "key",
      });
    }
  });

  it("anotherPayloadVersionCannotBeCheckedOnceTheSignatureIsValid", async () => {
    for (const v of [2, 0, "1", null]) {
      const token = await withPayload({ v });
      expect(await verifyPassport(token, [goldenKey], NOW), String(v)).toEqual({
        verdict: "cannot_check",
        reason: "version",
      });
    }
    // With a bad signature, the version is never read.
    const [header, , signature] = parts(golden.token);
    const unsigned = `${header}.${b64url(JSON.stringify({ ...golden.payload, v: 2 }))}.${signature}`;
    expect((await verifyPassport(unsigned, [goldenKey], NOW)).verdict).toBe("not_genuine");
  });

  it("expiredFromExpByTheGivenClockOnlyAfterAValidSignature", async () => {
    const exp = golden.payload.exp as number;

    expect((await verifyPassport(golden.token, [goldenKey], exp * 1000 - 1)).verdict).toBe("genuine");
    expect(await verifyPassport(golden.token, [goldenKey], exp * 1000)).toEqual({
      verdict: "expired",
      payload: golden.payload,
    });

    const [header, payload, signature] = parts(golden.token);
    const forged = `${header}.${payload}.${signature.replace(/^./, (c) => (c === "A" ? "B" : "A"))}`;
    expect((await verifyPassport(forged, [goldenKey], exp * 1000)).verdict).toBe("not_genuine");
  });

  // A valid signature rules out tampering: a payload HunarSetu signed but this
  // page can't read is a backend bug, never "not genuine".
  it("aSignedPayloadOfTheWrongShapeCannotBeChecked", async () => {
    for (const change of [
      { pid: 5 },
      { name: null },
      { trades: "ELECTRICIAN" },
      { trades: [{ trade: "PLUMBER", items: "4", mentors: 1 }] },
      { trades: [{ trade: "PLUMBER", items: 1.5, mentors: 1 }] },
      { iat: "today" },
      { exp: undefined },
    ]) {
      const token = await withPayload(change);
      expect(await verifyPassport(token, [goldenKey], NOW), JSON.stringify(change)).toEqual({
        verdict: "cannot_check",
        reason: "version",
      });
    }
  });

  it("aSignedPayloadThatCannotBeDecodedCannotBeChecked", async () => {
    const header = b64url(HEADER);
    for (const payload of [
      b64url("not json"),
      b64url(new Uint8Array([0xff, 0xfe, 0x7b, 0x7d])), // not UTF-8
      "AAECAx", // not canonical base64url
      "",
    ]) {
      const token = await signedParts(header, payload);
      expect(await verifyPassport(token, [goldenKey], NOW), payload).toEqual({
        verdict: "cannot_check",
        reason: "version",
      });
    }
  });

  // ZIP-215 (noble's default) accepts the identity point as a public key with
  // R = identity and s = 0 for any message; RFC 8032 strict mode must not.
  it("strictRfc8032RejectsASmallOrderKeyThatZip215Accepts", async () => {
    const identity = new Uint8Array(32);
    identity[0] = 0x01;
    const signature = new Uint8Array(64);
    signature[0] = 0x01;
    const [header, payload] = parts(golden.token);
    const token = `${header}.${payload}.${b64url(signature)}`;

    const result = await verifyPassport(token, [{ ...goldenKey, x: b64url(identity) }], NOW);
    expect(result.verdict).not.toBe("genuine");
  });
});
