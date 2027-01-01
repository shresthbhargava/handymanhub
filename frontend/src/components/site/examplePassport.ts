import type { PassportKey } from "@/lib/passport/verify";

/**
 * EXAMPLE-ONLY Ed25519 public key and compact JWS passport used strictly by the
 * interactive offline demo on the public marketing website.
 * The matching private seed was discarded immediately after signing this example.
 * Never used for real passports or accepted by any live verifier.
 */
export const EXAMPLE_PASSPORT_KEY: PassportKey = {
  kid: "example-demo-1",
  x: "ibSJ3dQzYc93UbY5hB6GyPbrIjqCGwMm5V8NcVhLyl4",
  notAfter: null,
};

/** Fixed reference clock (2 Jan 2027 IST) so the example never spuriously expires. */
export const EXAMPLE_NOW_MS = Date.UTC(2027, 0, 2, 6, 0, 0);

export const EXAMPLE_DEFAULT_COUNTS = {
  houseWiring: 12,
  plumbing: 5,
  houseWiringMentors: 3,
  plumbingMentors: 2,
} as const;

export const EXAMPLE_SIGNED_TOKEN =
  "eyJhbGciOiJFZERTQSIsImtpZCI6ImV4YW1wbGUtZGVtby0xIn0.eyJ2IjoxLCJwaWQiOiJleGFtcGxlLXBhc3Nwb3J0LWRlbW8iLCJuYW1lIjoi4KS44KWB4KSo4KWA4KSk4KS-IOCkteCksOCljeCkruCkviIsInRyYWRlcyI6W3sidHJhZGUiOiJIT1VTRV9XSVJJTkciLCJpdGVtcyI6MTIsIm1lbnRvcnMiOjN9LHsidHJhZGUiOiJQTFVNQklORyIsIml0ZW1zIjo1LCJtZW50b3JzIjoyfV0sImlhdCI6MTc5ODc2MTYwMCwiZXhwIjoxODE0MzgwMjAwfQ.JzSazpPGzcOT4olo-D8LBJ8LZFGWeKD467GM8fjl-0Z0iOeJvoCfQ2EAoDS2u8kscJ6HxNSbAmFy1WI5drxCCQ";

function base64UrlEncodeUtf8(text: string): string {
  const bytes = new TextEncoder().encode(text);
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

/**
 * Returns the original untouched signed JWS when counts match the signed values.
 * If the visitor alters either count, only the payload segment is re-encoded while
 * keeping the original header and signature bytes intact, so the real Ed25519
 * verification in `verifyPassport()` cryptographically detects tampering.
 */
export function buildExampleToken(houseWiringItems: number, plumbingItems: number): string {
  if (
    houseWiringItems === EXAMPLE_DEFAULT_COUNTS.houseWiring &&
    plumbingItems === EXAMPLE_DEFAULT_COUNTS.plumbing
  ) {
    return EXAMPLE_SIGNED_TOKEN;
  }

  const [headerPart, , signaturePart] = EXAMPLE_SIGNED_TOKEN.split(".");
  const tamperedPayload = {
    v: 1,
    pid: "example-passport-demo",
    name: "सुनीता वर्मा",
    trades: [
      {
        trade: "HOUSE_WIRING",
        items: houseWiringItems,
        mentors: EXAMPLE_DEFAULT_COUNTS.houseWiringMentors,
      },
      {
        trade: "PLUMBING",
        items: plumbingItems,
        mentors: EXAMPLE_DEFAULT_COUNTS.plumbingMentors,
      },
    ],
    iat: 1798761600,
    exp: 1814380200,
  };
  return `${headerPart}.${base64UrlEncodeUtf8(JSON.stringify(tamperedPayload))}.${signaturePart}`;
}

