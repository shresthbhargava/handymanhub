import { describe, expect, it } from "vitest";
import { contentSecurityPolicy } from "./csp";

const directive = (policy: string, name: string) => policy.split("; ").find((d) => d.startsWith(`${name} `));

describe("contentSecurityPolicy", () => {
  it("allows the API and the photo storage, and no other origin", () => {
    const policy = contentSecurityPolicy("https://api.example.org", "https://media.example.org/");

    expect(directive(policy, "connect-src")).toBe(
      "connect-src 'self' https://api.example.org https://media.example.org",
    );
    expect(directive(policy, "img-src")).toBe("img-src 'self' blob: data: https://media.example.org");
  });

  it("leaves storage out when none is set", () => {
    const policy = contentSecurityPolicy("http://localhost:8081", undefined);

    expect(directive(policy, "connect-src")).toBe("connect-src 'self' http://localhost:8081");
    expect(directive(policy, "img-src")).toBe("img-src 'self' blob: data:");
  });
});
