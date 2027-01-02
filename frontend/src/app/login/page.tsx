"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import {
  useEffect,
  useState,
  useSyncExternalStore,
  type ComponentType,
  type FormEvent,
  type SVGProps,
} from "react";
import { LanguageToggle } from "@/components/LanguageToggle";
import { Button, buttonClass } from "@/components/ui/Button";
import { Field } from "@/components/ui/Field";
import { ChecklistIcon, HelmetIcon, HouseIcon, KeyIcon, PlusIcon } from "@/components/ui/icons";
import { PageShell } from "@/components/ui/PageShell";
import { ApiError } from "@/lib/api/errors";
import type { AuthResponse } from "@/lib/api/types";
import { marketplaceEnabled } from "@/lib/marketplaceEnabled";
import { normalizePhone, PHONE, PIN } from "@/lib/phone";
import { registrationEnabled } from "@/lib/registrationEnabled";
import { ROLE_HOME, useServices, useStoredSession } from "@/lib/services";

/**
 * Who is logging in. Only the form follows from it: the server decides the
 * role, and a login lands on that role's home whichever mode was chosen.
 * Staff are admins (email) and assessors (phone and PIN).
 */
type Mode = "worker" | "mentor" | "customer" | "staff" | "assessor";
type Credential = "pin" | "email";

const MODES: { id: "worker" | "mentor" | "customer"; Icon: ComponentType<SVGProps<SVGSVGElement>> }[] = [
  { id: "worker", Icon: HelmetIcon },
  { id: "mentor", Icon: ChecklistIcon },
  { id: "customer", Icon: HouseIcon },
];

const CREDENTIAL: Record<Mode, Credential> = {
  worker: "pin",
  mentor: "pin",
  customer: "email",
  staff: "email",
  assessor: "pin",
};

type ErrorKey = "phoneInvalid" | "pinInvalid" | "emailRequired" | "invalid" | "tooMany" | "failed";

const noSubscription = () => () => {};

// The mode is kept in the address (/login/#staff), so that it can be linked to
// and bookmarked, and the staff link works before the script has loaded.
const modeListeners = new Set<() => void>();

function subscribeMode(listener: () => void) {
  modeListeners.add(listener);
  window.addEventListener("hashchange", listener);
  return () => {
    modeListeners.delete(listener);
    window.removeEventListener("hashchange", listener);
  };
}

function modeInAddress(): Mode {
  const hash = window.location.hash.slice(1);
  // Own keys only: "#toString" is no mode. (Object.hasOwn needs Chrome 93, newer
  // than some of the pilot's phones.)
  return Object.prototype.hasOwnProperty.call(CREDENTIAL, hash) ? (hash as Mode) : "worker";
}

function showMode(mode: Mode) {
  const { pathname, search } = window.location;
  // history.state is Next's: the router needs it kept.
  window.history.replaceState(window.history.state, "", mode === "worker" ? pathname + search : `#${mode}`);
  modeListeners.forEach((listener) => listener());
}

export default function LoginPage() {
  const t = useTranslations("login");
  const tLanding = useTranslations("landing");
  const router = useRouter();
  const { api } = useServices();
  const mode = useSyncExternalStore(subscribeMode, modeInAddress, () => "worker" as const);
  const credential = CREDENTIAL[mode];
  const staff = mode === "staff" || mode === "assessor";
  const [error, setError] = useState<ErrorKey | null>(null);
  const [sending, setSending] = useState(false);
  // False in the exported HTML: nothing may be pressed before the script can answer.
  const ready = useSyncExternalStore(noSubscription, () => true, () => false);
  // Someone already signed in goes to their own screens; logging in as another
  // user starts from the header's logout.
  const signedIn = useStoredSession();
  useEffect(() => {
    if (signedIn) router.replace(ROLE_HOME[signedIn.role]);
  }, [signedIn, router]);

  function choose(next: Mode) {
    showMode(next);
    setError(null);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const field = (name: string) => String(form.get(name) ?? "");

    let attempt: () => Promise<AuthResponse>;
    if (credential === "pin") {
      const phone = normalizePhone(field("phone"));
      const pin = field("pin");
      if (!PHONE.test(phone)) return setError("phoneInvalid");
      if (!PIN.test(pin)) return setError("pinInvalid");
      attempt = () => api.pinLogin(phone, pin);
    } else {
      const email = field("email").trim();
      const password = field("password");
      if (!email || !password) return setError("emailRequired");
      attempt = () => api.emailLogin(email, password);
    }

    setError(null);
    setSending(true);
    try {
      const { role } = await attempt();
      router.replace(ROLE_HOME[role]);
    } catch (e) {
      const status = e instanceof ApiError ? e.status : null;
      setError(status === 401 ? "invalid" : status === 429 ? "tooMany" : "failed");
      setSending(false);
    }
  }

  return (
    <PageShell title={t("title")} word="login" wide actions={<LanguageToggle className={buttonClass("quiet")} />}>
      <div className="mt-6 grid gap-x-14 gap-y-8 lg:mt-10 lg:grid-cols-[minmax(0,24rem)_minmax(0,1fr)] lg:grid-rows-[auto_1fr]">
        <section aria-labelledby="login-who">
          <h2 id="login-who" className="font-body text-base font-semibold text-muted">
            {t("who")}
          </h2>
          <div role="group" aria-labelledby="login-who" className="mt-3 grid gap-2.5">
            {MODES.map(({ id, Icon }) => {
              const pressed = mode === id;
              return (
                <button
                  key={id}
                  type="button"
                  aria-pressed={pressed}
                  aria-labelledby={`mode-${id}`}
                  aria-describedby={`mode-${id}-how`}
                  disabled={!ready}
                  onClick={() => choose(id)}
                  className={
                    "group flex min-h-16 w-full items-center gap-4 rounded-lg border-2 px-3.5 py-2.5 text-start font-normal " +
                    "border-line bg-transparent text-ink hover:border-field disabled:cursor-default " +
                    "aria-pressed:border-accent aria-pressed:bg-surface"
                  }
                >
                  <span
                    className={
                      "grid size-11 shrink-0 place-items-center rounded-md bg-ink/6 text-ink " +
                      "group-aria-pressed:bg-accent group-aria-pressed:text-on-accent"
                    }
                  >
                    <Icon className="size-6" />
                  </span>
                  <span className="grid min-w-0 flex-1">
                    <span id={`mode-${id}`} className="font-display text-lg font-bold">
                      {t(`mode.${id}.label`)}
                    </span>
                    <span id={`mode-${id}-how`} className="text-sm text-muted">
                      {t(`mode.${id}.how`)}
                    </span>
                  </span>
                  {/* Which one is chosen, drawn as well as read out (aria-pressed). */}
                  <span
                    aria-hidden="true"
                    className="grid size-6 shrink-0 place-items-center rounded-full border-2 border-field group-aria-pressed:border-accent"
                  >
                    <span className="size-3 rounded-full bg-accent opacity-0 group-aria-pressed:opacity-100" />
                  </span>
                </button>
              );
            })}
          </div>
        </section>

        <section aria-labelledby="login-form" className="lg:row-span-2 lg:border-s lg:border-line lg:ps-14">
          {staff ? (
            <>
              <h2 id="login-form" className="text-xl">
                {t("staffTitle")}
              </h2>
              <p className="mt-1 max-w-prose text-muted">{t("staffIntro")}</p>
              <div role="group" aria-label={t("staffMethod")} className="mt-4 inline-flex rounded-md border-2 border-ink p-0.5">
                {(["staff", "assessor"] as const).map((id) => (
                  <button
                    key={id}
                    type="button"
                    aria-pressed={mode === id}
                    disabled={!ready}
                    onClick={() => choose(id)}
                    className="min-h-12 rounded-sm px-4 font-semibold text-ink aria-pressed:bg-ink aria-pressed:text-page"
                  >
                    {t(id === "staff" ? "emailTab" : "pinTab")}
                  </button>
                ))}
              </div>
            </>
          ) : (
            <>
              {/* The chosen button already shows it: here only for screen readers. */}
              <h2 id="login-form" className="sr-only">
                {t(`mode.${mode}.label`)}
              </h2>
              <p className="max-w-prose text-muted">{t(`mode.${mode}.intro`)}</p>
            </>
          )}

          {/* post: a form sent without the script must never put a PIN in the URL. */}
          <form method="post" noValidate onSubmit={submit} className="mt-6 grid max-w-md gap-5">
            {credential === "pin" ? (
              <div key="pin" className="grid gap-5">
                <Field
                  label={t("phone")}
                  name="phone"
                  type="tel"
                  inputMode="numeric"
                  autoComplete="username"
                  maxLength={16}
                />
                <Field
                  label={t("pin")}
                  hint={t("pinHint")}
                  name="pin"
                  type="password"
                  inputMode="numeric"
                  autoComplete="current-password"
                  maxLength={6}
                />
              </div>
            ) : (
              <div key="email" className="grid gap-5">
                <Field label={t("email")} name="email" type="email" autoComplete="username" />
                <Field label={t("password")} name="password" type="password" autoComplete="current-password" />
              </div>
            )}
            {error && (
              <p role="alert" className="border-s-4 border-danger ps-3 font-semibold text-danger">
                {t(error)}
              </p>
            )}
            <Button variant="primary" type="submit" disabled={!ready || sending} className="w-full text-lg">
              {t("submit")}
            </Button>
          </form>

          {credential === "pin" && <p className="mt-5 max-w-md text-sm text-muted">{t("forgotPin")}</p>}
          {/* A new customer signs up; the server's own switch still decides (the pilot's is off). */}
          {mode === "customer" && registrationEnabled() && (
            <p className="mt-5 flex max-w-md flex-wrap items-center gap-x-2 border-t border-line pt-4">
              <span className="text-muted">{t("newHere")}</span>
              <Link
                href="/register/"
                className="inline-flex min-h-12 items-center gap-2 rounded-md font-semibold text-link underline underline-offset-4"
              >
                <PlusIcon className="size-5 shrink-0" />
                {t("createAccount")}
              </Link>
            </p>
          )}
          {mode === "customer" && !marketplaceEnabled() && (
            <p className="mt-5 flex max-w-md gap-2.5 border-t border-line pt-4 text-muted">
              <HouseIcon className="mt-0.5 size-5 shrink-0" />
              {tLanding("roles.customer.afterPilot")}
            </p>
          )}
          {staff && <p className="mt-5 max-w-md text-sm text-muted">{t("notStaff")}</p>}
        </section>
        {/* After the form on a phone, under the choices on a wide screen. */}
        <p className="lg:col-start-1 lg:row-start-2">
          <a
            href="#staff"
            aria-current={staff ? "true" : undefined}
            onClick={(event) => {
              event.preventDefault();
              choose("staff");
            }}
            className={
              "inline-flex min-h-12 items-center gap-2 rounded-md font-semibold text-link underline underline-offset-4 " +
              "aria-[current=true]:text-ink aria-[current=true]:no-underline max-lg:aria-[current=true]:hidden"
            }
          >
            <KeyIcon className="size-5 shrink-0" />
            {t("staff")}
          </a>
        </p>
      </div>
    </PageShell>
  );
}
