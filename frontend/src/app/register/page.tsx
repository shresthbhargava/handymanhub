"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState, useSyncExternalStore, type FormEvent } from "react";
import { LanguageToggle } from "@/components/LanguageToggle";
import { Button, buttonClass } from "@/components/ui/Button";
import { Field } from "@/components/ui/Field";
import { Notice } from "@/components/ui/Notice";
import { PageShell } from "@/components/ui/PageShell";
import { ApiError } from "@/lib/api/errors";
import { MIN_PASSWORD, signUpRefusal, type SignUpRefusal } from "@/lib/signUp";
import { registrationEnabled } from "@/lib/registrationEnabled";
import { ROLE_HOME, useServices, useStoredSession } from "@/lib/services";

type Problem = "nameRequired" | "emailInvalid" | "passwordShort";

const noSubscription = () => () => {};

/**
 * A customer signs themselves up: name, email and a password of 8 or more. On
 * success they are signed in and go to the customer screens. Offered only where
 * NEXT_PUBLIC_REGISTRATION_ENABLED is on; the server's own switch still decides.
 */
export default function RegisterPage() {
  const t = useTranslations("register");
  const tLogin = useTranslations("login");
  const router = useRouter();
  const { api } = useServices();
  const [problems, setProblems] = useState<Problem[]>([]);
  const [refusal, setRefusal] = useState<SignUpRefusal | null>(null);
  const [sending, setSending] = useState(false);
  // False in the exported HTML: nothing may be pressed before the script can answer.
  const ready = useSyncExternalStore(noSubscription, () => true, () => false);
  const signedIn = useStoredSession();
  useEffect(() => {
    if (signedIn) router.replace(ROLE_HOME[signedIn.role]);
  }, [signedIn, router]);

  const open = registrationEnabled();

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const name = String(form.get("name") ?? "").trim();
    const email = String(form.get("email") ?? "").trim();
    const password = String(form.get("password") ?? "");

    const found: Problem[] = [];
    if (name.length < 2) found.push("nameRequired");
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) found.push("emailInvalid");
    if (password.length < MIN_PASSWORD) found.push("passwordShort");
    setProblems(found);
    setRefusal(null);
    if (found.length > 0) return;

    setSending(true);
    try {
      const { role } = await api.register(name, email, password);
      router.replace(ROLE_HOME[role]);
    } catch (e) {
      // The error only: the request holds a password.
      console.warn("Could not sign up", e instanceof ApiError ? e.status : e);
      setRefusal(signUpRefusal(e));
      setSending(false);
    }
  }

  const error = (problem: Problem) => (problems.includes(problem) ? t(problem) : undefined);

  return (
    <PageShell title={t("title")} word="register" actions={<LanguageToggle className={buttonClass("quiet")} />}>
      {open ? (
        <>
          <p className="max-w-prose text-muted">{t("intro")}</p>
          {/* post: a form sent without the script must never put a password in the URL. */}
          <form method="post" noValidate onSubmit={submit} className="mt-6 grid max-w-md gap-5">
            <Field label={t("name")} name="name" autoComplete="name" maxLength={100} error={error("nameRequired")} />
            <Field
              label={t("email")}
              name="email"
              type="email"
              autoComplete="email"
              maxLength={254}
              error={error("emailInvalid")}
            />
            <Field
              label={t("password")}
              hint={t("passwordHint")}
              name="password"
              type="password"
              autoComplete="new-password"
              minLength={MIN_PASSWORD}
              maxLength={100}
              error={error("passwordShort")}
            />
            <div aria-live="polite">{sending && <p className="text-muted">{t("sending")}</p>}</div>
            {refusal && (
              <p role="alert" className="border-s-4 border-danger ps-3 font-semibold text-danger">
                {refusal === "tooMany" ? tLogin("tooMany") : t(refusal)}
              </p>
            )}
            <Button variant="primary" type="submit" disabled={!ready || sending} className="w-full text-lg">
              {t("submit")}
            </Button>
          </form>
        </>
      ) : (
        <Notice tone="info" role="status" className="mt-5 max-w-md">
          {t("closed")}
        </Notice>
      )}
      <p className="mt-6 flex max-w-md flex-wrap items-center gap-x-2 border-t border-line pt-4">
        <span className="text-muted">{t("haveAccount")}</span>
        <Link
          href="/login/#customer"
          className="inline-flex min-h-12 items-center rounded-md font-semibold text-link underline underline-offset-4"
        >
          {t("logIn")}
        </Link>
      </p>
    </PageShell>
  );
}
