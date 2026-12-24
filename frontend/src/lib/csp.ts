import { API_BASE_URL } from "./api/client";

/**
 * The pages' Content-Security-Policy, fixed when they are built. Scripts come
 * only from the app, and it can talk only to itself, the API and photo storage
 * (NEXT_PUBLIC_MEDIA_ORIGIN, where presigned upload and download URLs point).
 */
export function contentSecurityPolicy(
  apiBaseUrl: string = API_BASE_URL,
  mediaUrl: string | undefined = process.env.NEXT_PUBLIC_MEDIA_ORIGIN,
): string {
  // Origins only: a source with a path would match that one path.
  const api = new URL(apiBaseUrl).origin;
  const media = mediaUrl ? [new URL(mediaUrl).origin] : [];
  return [
    "default-src 'self'",
    ["connect-src 'self'", api, ...media].join(" "),
    ["img-src 'self' blob: data:", ...media].join(" "),
    // Next's static export starts itself with inline scripts.
    "script-src 'self' 'unsafe-inline'",
    "style-src 'self' 'unsafe-inline'",
  ].join("; ");
}
