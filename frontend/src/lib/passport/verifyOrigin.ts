const LOCAL_HOSTS = ["localhost", "127.0.0.1"];

/** A local build (the e2e run included): the API on this machine, and not Vercel's production. */
const isLocalBuild = (env: Record<string, string | undefined>) =>
  env.VERCEL_ENV !== "production" &&
  LOCAL_HOSTS.includes(new URL(env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8081").hostname);

const isOrigin = (value: string, localBuild: boolean) => {
  try {
    const url = new URL(value);
    // Plain http only on this machine, and only for a local build.
    const secure =
      url.protocol === "https:" || (localBuild && url.protocol === "http:" && LOCAL_HOSTS.includes(url.hostname));
    return secure && value.replace(/\/$/, "") === url.origin;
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
  const localBuild = isLocalBuild(env);
  if (origin) {
    if (isOrigin(origin, localBuild)) return;
    throw new Error(
      "NEXT_PUBLIC_VERIFY_ORIGIN must be an https origin only, such as https://<app-domain> " +
        `(http only for localhost or 127.0.0.1, in a local build), not ${JSON.stringify(origin)}`,
    );
  }
  if (localBuild) return;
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
