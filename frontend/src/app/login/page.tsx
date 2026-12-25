"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState, useSyncExternalStore, type FormEvent } from "react";
import { LanguageToggle } from "@/components/LanguageToggle";
import { ApiError } from "@/lib/api/errors";
import type { AuthResponse } from "@/lib/api/types";
import { normalizePhone, PHONE, PIN } from "@/lib/phone";
import { ROLE_HOME, useServices, useStoredSession } from "@/lib/services";


const TABS = [
  { id: "pin", icon: "📱", label: "pinTab" },
  { id: "email", icon: "✉️", label: "emailTab" },
] as const;

type Tab = (typeof TABS)[number]["id"];
type ErrorKey = "phoneInvalid" | "pinInvalid" | "emailRequired" | "invalid" | "tooMany" | "failed";

const noSubscription = () => () => {};

export default function LoginPage() {
  const t = useTranslations("login");
  const router = useRouter();
  const { api } = useServices();
  const [tab, setTab] = useState<Tab>("pin");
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

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const field = (name: string) => String(form.get(name) ?? "");

    let attempt: () => Promise<AuthResponse>;
    if (tab === "pin") {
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
    <main>
      <LanguageToggle />
      <h1>{t("title")}</h1>
      <div role="tablist" className="tabs">
        {TABS.map(({ id, icon, label }) => (
          <button
            key={id}
            type="button"
            role="tab"
            aria-selected={tab === id}
            disabled={!ready}
            onClick={() => {
              setTab(id);
              setError(null);
            }}
          >
            <span aria-hidden="true">{icon}</span> {t(label)}
          </button>
        ))}
      </div>
      {/* post: a form sent without the script must never put a PIN in the URL. */}
      <form method="post" noValidate onSubmit={submit}>
        {tab === "pin" ? (
          <div key="pin" className="fields">
            <label>
              {t("phone")}
              <input name="phone" type="tel" inputMode="numeric" autoComplete="username" maxLength={16} />
            </label>
            <label>
              {t("pin")}
              <input name="pin" type="password" inputMode="numeric" autoComplete="current-password" maxLength={6} />
            </label>
          </div>
        ) : (
          <div key="email" className="fields">
            <label>
              {t("email")}
              <input name="email" type="email" autoComplete="username" />
            </label>
            <label>
              {t("password")}
              <input name="password" type="password" autoComplete="current-password" />
            </label>
          </div>
        )}
        {error && <p role="alert">{t(error)}</p>}
        <button type="submit" disabled={!ready || sending}>
          <span aria-hidden="true">➡️</span> {t("submit")}
        </button>
      </form>
    </main>
  );
}
