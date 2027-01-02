"use client";

import { useCallback, useMemo, useState, type FormEvent } from "react";
import { useAccountMessages } from "@/components/account/useAccountMessages";
import { useLogout } from "@/components/AppHeader";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button } from "@/components/ui/Button";
import { Field } from "@/components/ui/Field";
import { BookIcon, ListIcon, LogoutIcon, MapPinIcon, RetryIcon, SaveIcon, SearchIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, NavRow, Screen, Section, Title } from "@/components/ui/Screen";
import { accountApi, failureOf, isName, PASSWORD_MAX, PASSWORD_MIN, type Account } from "@/lib/api/account";
import { classify } from "@/lib/api/errors";
import { CUSTOMER_HOME } from "@/lib/customerHome";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

/** The customer's own account: their name, their password, logging out, and the way to the rest. */
export default function CustomerAccountPage() {
  return (
    <CustomerGate>
      <AccountScreen />
    </CustomerGate>
  );
}

function AccountScreen() {
  const customer = useCustomer();
  return customer ? <AccountFor customer={customer} /> : <Loading />;
}

function AccountFor({ customer: { session } }: { customer: Customer }) {
  const { m } = useAccountMessages();
  const t = m.account;
  const { api } = useServices();
  const online = useIsOnline();
  const logout = useLogout();
  const client = useMemo(() => accountApi(api, session.userId), [api, session.userId]);
  const load = useCallback(() => client.account(), [client]);
  const [loaded, retry] = useLoad(load);

  const header = (
    <>
      <BackLink href={CUSTOMER_HOME}>{t.back}</BackLink>
      <Title>{t.title}</Title>
    </>
  );

  let body;
  if (loaded.state === "loading") body = <Loading inline />;
  else if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    body = (
      <>
        <Notice tone={offline ? "offline" : "danger"} role="alert">
          {offline ? t.offline : t.failed}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {t.retry}
        </Button>
      </>
    );
  } else body = <AccountForms account={loaded.data} client={client} userId={session.userId} />;

  return (
    <Screen word="customer">
      {header}
      {body}
      <Section id="account-more" title={t.more}>
        <ul className="mt-2 border-t border-line">
          {(
            [
              ["/customer/addresses/", MapPinIcon, t.addresses],
              ["/customer/bookings/", ListIcon, t.bookings],
              ["/customer/help/", BookIcon, t.help],
              [CUSTOMER_HOME, SearchIcon, t.home],
            ] as const
          ).map(([href, Icon, label]) => (
            <li key={href} className="border-b border-line">
              <NavRow href={href} Icon={Icon}>
                {label}
              </NavRow>
            </li>
          ))}
        </ul>
        <Button variant="secondary" onClick={logout} className="mt-8">
          <LogoutIcon className="size-5 shrink-0" />
          {t.logout}
        </Button>
      </Section>
    </Screen>
  );
}

type Client = ReturnType<typeof accountApi>;

function AccountForms({ account, client, userId }: { account: Account; client: Client; userId: number }) {
  const { m } = useAccountMessages();
  const t = m.account;
  const { session: store } = useServices();
  const online = useIsOnline();

  const [name, setName] = useState(account.name);
  const [nameNote, setNameNote] = useState<{ tone: "ok" | "danger" | "offline"; text: string } | null>(null);
  const [nameError, setNameError] = useState(false);
  const [savingName, setSavingName] = useState(false);

  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [passwordNote, setPasswordNote] = useState<{ tone: "ok" | "danger" | "offline"; text: string } | null>(null);
  const [changing, setChanging] = useState(false);

  async function saveName(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNameNote(null);
    if (!isName(name)) return setNameError(true);
    setNameError(false);
    setSavingName(true);
    try {
      const saved = await client.rename(name.trim());
      setName(saved.name);
      // The bar's "signed in as" reads the stored session.
      const stored = await store.load().catch(() => null);
      if (stored?.userId === userId) await store.save({ ...stored, name: saved.name }).catch(() => {});
      setNameNote({ tone: "ok", text: t.nameSaved });
    } catch (e) {
      console.warn("Could not rename", e);
      const why = failureOf(e);
      if (why === "invalid") setNameError(true);
      else setNameNote(why === "offline" ? { tone: "offline", text: t.offline } : { tone: "danger", text: t.error });
    } finally {
      setSavingName(false);
    }
  }

  async function changePassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPasswordNote(null);
    if (next.length < PASSWORD_MIN) return setPasswordError(t.passwordShort);
    if (next.length > PASSWORD_MAX) return setPasswordError(t.passwordLong);
    setPasswordError(null);
    setChanging(true);
    try {
      // This phone's own refresh token: it stays signed in, every other one is logged out.
      const stored = await store.load().catch(() => null);
      await client.changePassword(current, next, stored?.userId === userId ? stored.refreshToken : undefined);
      setCurrent("");
      setNext("");
      setPasswordNote({ tone: "ok", text: t.passwordDone });
    } catch (e) {
      console.warn("Could not change the password", e);
      const why = failureOf(e);
      // The new one was checked above, so a 400 is the current one.
      setPasswordNote(
        why === "invalid"
          ? { tone: "danger", text: t.passwordWrong }
          : why === "tooMany"
            ? { tone: "danger", text: t.tooMany }
            : why === "offline"
              ? { tone: "offline", text: t.offline }
              : { tone: "danger", text: t.error },
      );
    } finally {
      setChanging(false);
    }
  }

  return (
    <>
      {!online && (
        <Notice tone="offline" role="status" className="mb-4">
          {t.offline}
        </Notice>
      )}
      <form onSubmit={saveName} noValidate className="grid gap-5">
        <Field
          label={t.name}
          autoComplete="name"
          maxLength={100}
          value={name}
          onChange={(event) => setName(event.target.value)}
          error={nameError ? t.nameInvalid : undefined}
        />
        <Field label={t.email} hint={t.emailHint} type="email" value={account.email} readOnly />
        <div aria-live="polite">
          {nameNote && (
            <Notice tone={nameNote.tone} role={nameNote.tone === "ok" ? "status" : "alert"}>
              {nameNote.text}
            </Notice>
          )}
        </div>
        <Button
          type="submit"
          variant="primary"
          disabled={savingName || !online}
          className="w-full sm:w-auto sm:justify-self-start"
        >
          <SaveIcon className="size-5 shrink-0" />
          {savingName ? t.sending : t.saveName}
        </Button>
      </form>

      <Section id="account-password" title={t.passwordTitle}>
        <form onSubmit={changePassword} noValidate className="mt-4 grid gap-5">
          <Field
            label={t.current}
            type="password"
            autoComplete="current-password"
            value={current}
            onChange={(event) => setCurrent(event.target.value)}
          />
          <Field
            label={t.next}
            hint={t.nextHint}
            type="password"
            autoComplete="new-password"
            value={next}
            onChange={(event) => setNext(event.target.value)}
            error={passwordError ?? undefined}
          />
          <div aria-live="polite">
            {passwordNote && (
              <Notice tone={passwordNote.tone} role={passwordNote.tone === "ok" ? "status" : "alert"}>
                {passwordNote.text}
              </Notice>
            )}
          </div>
          <Button
            type="submit"
            variant="secondary"
            disabled={changing || !online || current === ""}
            className="w-full sm:w-auto sm:justify-self-start"
          >
            {changing ? t.sending : t.changePassword}
          </Button>
        </form>
      </Section>
    </>
  );
}
