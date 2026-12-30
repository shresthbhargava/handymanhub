const LOCAL_HOSTS = ["localhost", "127.0.0.1"];

const isOrigin = (value: string) => {
  try {
    const url = new URL(value);
    return (url.protocol === "https:" || url.protocol === "http:") && value.replace(/\/$/, "") === url.origin;
  } catch {
    return false;
  }
};

/**
 * Throws if a build that will be deployed has no NEXT_PUBLIC_VERIFY_ORIGIN, or
 * has one that is not an origin. Every passport link would otherwise point at
 * whatever address the worker opened the app on, a preview deployment
 * included, which may be gone by the time an employer scans it.
 */
export function requireVerifyOrigin(env: Record<string, string | undefined>): void {
  const origin = env.NEXT_PUBLIC_VERIFY_ORIGIN;
  if (origin) {
    if (isOrigin(origin)) return;
    throw new Error(
      `NEXT_PUBLIC_VERIFY_ORIGIN must be an origin only, such as https://<app-domain>, not ${JSON.stringify(origin)}`,
    );
  }
  const api = new URL(env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8081");
  if (env.VERCEL_ENV !== "production" && LOCAL_HOSTS.includes(api.hostname)) return;
  throw new Error(
    "NEXT_PUBLIC_VERIFY_ORIGIN is not set, so passport QR codes would have no lasting address. Set it to " +
      "the production app's origin, e.g. https://<app-domain>",
  );
}

/**
 * The link in a passport's QR code. The token is in the fragment, which
 * browsers never send to a server. `builtIn` is NEXT_PUBLIC_VERIFY_ORIGIN;
 * only a local build can lack it, and then this page's own origin is used.
 */
export function passportLink(
  token: string,
  builtIn: string | undefined = process.env.NEXT_PUBLIC_VERIFY_ORIGIN,
  here: string = window.location.origin,
): string {
  return `${(builtIn || here).replace(/\/$/, "")}/verify/#${token}`;
}
