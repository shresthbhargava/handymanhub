import { readFileSync } from "node:fs";
import { signAsync } from "@noble/ed25519";
import type { PassportKey } from "./verify";

/** The backend's golden passport (RFC 8032 TEST 1 key), read where JUnit reads it. */
export const golden: {
  signingKeyPkcs8: string;
  publicKeyRaw: string;
  kid: string;
  payload: Record<string, unknown>;
  token: string;
} = JSON.parse(
  readFileSync(new URL("../../../../src/test/resources/passport/golden-token.json", import.meta.url), "utf8"),
);

export const goldenKey: PassportKey = { kid: golden.kid, x: golden.publicKeyRaw, notAfter: null };

// The PKCS#8 of an Ed25519 key ends with the 32-byte seed.
const seed = new Uint8Array(Buffer.from(golden.signingKeyPkcs8, "base64").subarray(-32));

export const b64url = (bytes: Uint8Array | string) =>
  Buffer.from(typeof bytes === "string" ? new TextEncoder().encode(bytes) : bytes).toString("base64url");

/** A token signed with the golden key over exactly the two encoded parts given. */
export async function signedParts(headerPart: string, payloadPart: string) {
  const input = `${headerPart}.${payloadPart}`;
  const signature = await signAsync(new TextEncoder().encode(input), seed);
  return `${input}.${b64url(signature)}`;
}

/** A token signed with the golden key over exactly the header and payload text given. */
export const signed = (headerJson: string, payloadJson: string) =>
  signedParts(b64url(headerJson), b64url(payloadJson));

/** The golden payload with some fields changed, signed under the golden kid. */
export const withPayload = (change: Record<string, unknown>) =>
  signed(JSON.stringify({ alg: "EdDSA", kid: golden.kid }), JSON.stringify({ ...golden.payload, ...change }));
