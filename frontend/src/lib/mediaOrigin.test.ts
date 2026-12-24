import { describe, expect, it } from "vitest";
import { requireMediaOrigin } from "./mediaOrigin";

const REMOTE = "https://api.example.org";
const MEDIA = "https://account.r2.cloudflarestorage.com";

describe("requireMediaOrigin", () => {
  it("refuses a build for a remote API without the media origin, naming it", () => {
    expect(() => requireMediaOrigin({ NEXT_PUBLIC_API_BASE_URL: REMOTE })).toThrow(
      /NEXT_PUBLIC_MEDIA_ORIGIN.*https:\/\//,
    );
    expect(() => requireMediaOrigin({ NEXT_PUBLIC_API_BASE_URL: REMOTE, NEXT_PUBLIC_MEDIA_ORIGIN: "" })).toThrow();
  });

  it("refuses Vercel's production build without it, whatever the API", () => {
    expect(() => requireMediaOrigin({ VERCEL_ENV: "production" })).toThrow();
  });

  it("lets a local build go without it", () => {
    expect(() => requireMediaOrigin({})).not.toThrow();
    expect(() => requireMediaOrigin({ NEXT_PUBLIC_API_BASE_URL: "http://localhost:8081" })).not.toThrow();
    expect(() => requireMediaOrigin({ NEXT_PUBLIC_API_BASE_URL: "http://127.0.0.1:8081" })).not.toThrow();
  });

  it("accepts a build that has it", () => {
    expect(() =>
      requireMediaOrigin({
        NEXT_PUBLIC_API_BASE_URL: REMOTE,
        NEXT_PUBLIC_MEDIA_ORIGIN: MEDIA,
        VERCEL_ENV: "production",
      }),
    ).not.toThrow();
  });
});
