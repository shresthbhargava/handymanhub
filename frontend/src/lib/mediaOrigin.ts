const LOCAL_HOSTS = ["localhost", "127.0.0.1"];

/**
 * Throws if a build that will be deployed has no NEXT_PUBLIC_MEDIA_ORIGIN. Its
 * Content-Security-Policy would block every photo upload, which the phone takes
 * for having no network: the photos would wait on it for ever.
 */
export function requireMediaOrigin(env: Record<string, string | undefined>): void {
  if (env.NEXT_PUBLIC_MEDIA_ORIGIN) return;
  const api = new URL(env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8081");
  if (env.VERCEL_ENV !== "production" && LOCAL_HOSTS.includes(api.hostname)) return;
  throw new Error(
    "NEXT_PUBLIC_MEDIA_ORIGIN is not set, so photos could not be uploaded. Set it to the origin " +
      "of the photo storage's presigned URLs, e.g. https://<account>.r2.cloudflarestorage.com",
  );
}
