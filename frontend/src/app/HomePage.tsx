"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import type { ComponentType, ReactNode, SVGProps } from "react";
import { LanguageToggle } from "@/components/LanguageToggle";
import { Button, buttonClass } from "@/components/ui/Button";
import {
  BridgeMark,
  ChecklistIcon,
  EyeIcon,
  HelmetIcon,
  HouseIcon,
  SealIcon,
  SignalIcon,
  TallyIcon,
} from "@/components/ui/icons";
import { Wordmark } from "@/components/ui/PageShell";
import { marketplaceEnabled } from "@/lib/marketplaceEnabled";
import { passportsEnabled } from "@/lib/passport/enabled";

type Account = { name: string; onLogout: () => void };

const WIDTH = "mx-auto w-full max-w-6xl px-4 sm:px-8";

/**
 * The public homepage: what HunarSetu is, how it works for each role, and
 * what a passport promises. `account` is a signed-in customer, who stays here.
 */
export function HomePage({ account }: { account?: Account }) {
  const t = useTranslations("landing");
  const tCommon = useTranslations("common");

  return (
    <div className="ds flex min-h-dvh flex-col overflow-x-clip">
      <header className={`${WIDTH} flex flex-wrap items-center gap-x-2 gap-y-1 py-2`}>
        <span className="me-auto">
          <Wordmark />
        </span>
        <LanguageToggle className={buttonClass("quiet")} />
        {account ? (
          <>
            <span className="text-sm text-muted">{t("signedInAs", { name: account.name })}</span>
            <Button variant="secondary" onClick={account.onLogout}>
              {tCommon("logout")}
            </Button>
          </>
        ) : (
          // The hero's own "Log in" is just below on a phone.
          <Link href="/login/" className={`${buttonClass("secondary")} max-sm:hidden`}>
            {t("login")}
          </Link>
        )}
      </header>

      {/* m-0, max-w-none and p-0 undo the old screens' main rule (globals.css, legacy). */}
      <main className="m-0 max-w-none flex-1 p-0">
        <Hero account={account} />
        <Roles />
        <Trust />
      </main>

      <Footer />
    </div>
  );
}

function Hero({ account }: { account?: Account }) {
  const t = useTranslations("landing");
  // The pilot build has no passports yet: say what will come, not what is there.
  const passports = passportsEnabled();
  return (
    <section aria-labelledby="home-title" className={`${WIDTH} grid items-center gap-10 pt-8 pb-14 lg:grid-cols-[1fr_1fr] lg:gap-16 lg:pt-14 lg:pb-20`}>
      <div>
        <h1 id="home-title" className="max-w-[16ch] text-2xl font-extrabold wrap-break-word">
          {t("title")}
        </h1>
        <p className="mt-5 max-w-[38ch] text-lg text-muted">{t(passports ? "lead" : "leadLater")}</p>
        <div className="mt-8 flex flex-wrap gap-3">
          {!account && (
            <Link href="/login/" className={`${buttonClass("primary")} text-lg`}>
              {t("login")}
            </Link>
          )}
          <Link href="/verify/" className={`${buttonClass("secondary")} text-lg`}>
            {t("verify")}
          </Link>
        </div>
        {!passports && (
          <p className="mt-6 flex max-w-[38ch] gap-2.5 text-muted">
            <SealIcon className="mt-0.5 size-5 shrink-0" />
            {t("passportsLater")}
          </p>
        )}
        {account && !marketplaceEnabled() && (
          <p className="mt-3 flex max-w-[38ch] gap-2.5 text-muted">
            <HouseIcon className="mt-0.5 size-5 shrink-0" />
            {t("roles.customer.afterPilot")}
          </p>
        )}
      </div>

      {/* The passport lies on the site slate, like a badge on a table. */}
      {/* On a wide screen it runs off the right edge of the window. */}
      <div className="relative -mx-4 grid place-items-center overflow-hidden bg-foot px-8 py-12 sm:mx-0 sm:rounded-lg lg:-me-[max(2rem,calc((100vw-72rem)/2+2rem))] lg:rounded-e-none lg:py-20">
        <div aria-hidden="true" className="ruler absolute inset-x-0 top-0 h-3 opacity-30 [--ruler-color:var(--color-limewash)]" />
        <PassportCard />
      </div>
    </section>
  );
}

/** An example of the real passport: a name and, for each trade, counts only. */
function PassportCard() {
  const t = useTranslations("landing.card");
  const trades = [
    { name: t("trade1"), items: 12, mentors: 3 },
    { name: t("trade2"), items: 5, mentors: 2 },
  ];
  return (
    <figure
      aria-label={t("caption")}
      className="relative w-full max-w-[22rem] -rotate-2 overflow-hidden rounded-lg bg-surface text-ink shadow-badge motion-safe:animate-badge-in"
    >
      <div className="bg-helmet px-5 pt-3 text-site-slate">
        {/* The slot a lanyard goes through. */}
        <div aria-hidden="true" className="mx-auto h-2 w-14 rounded-full bg-site-slate/75" />
        <div className="mt-3 flex items-center justify-between gap-3">
          <p className="font-display text-lg font-extrabold">{t("band")}</p>
          <p className="rounded-full border-2 border-site-slate px-2.5 text-sm font-semibold">{t("example")}</p>
        </div>
        <div aria-hidden="true" className="ruler -mx-5 mt-3 h-3" />
      </div>

      <div className="px-5 pt-5 pb-4">
        <p className="font-display text-xl font-bold">{t("name")}</p>
        <table className="mt-4 w-full border-collapse text-start">
          <thead>
            <tr className="text-sm text-muted">
              <th scope="col" className="pb-1 text-start font-normal">
                {t("trade")}
              </th>
              <th scope="col" className="pb-1 text-end font-normal">
                {t("items")}
              </th>
              <th scope="col" className="pb-1 ps-4 text-end font-normal">
                {t("mentors")}
              </th>
            </tr>
          </thead>
          <tbody>
            {trades.map(({ name, items, mentors }) => (
              <tr key={name} className="border-t border-line">
                <th scope="row" className="py-2 text-start font-semibold">
                  {name}
                </th>
                <td className="py-2 text-end font-display text-xl font-bold tabular-nums">{items}</td>
                <td className="py-2 ps-4 text-end font-display text-xl font-bold tabular-nums">{mentors}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <p className="mt-3 text-sm text-muted">{t("validUntil")}</p>
        <p className="text-sm text-muted">{t("countsOnly")}</p>
      </div>

      <div className="flex items-center gap-2 border-t-2 border-dashed border-line px-5 py-3 text-ok">
        <SealIcon className="size-6 shrink-0" />
        <p className="font-semibold">{t("signed")}</p>
      </div>
    </figure>
  );
}

type Role = {
  id: "worker" | "mentor" | "customer";
  Icon: ComponentType<SVGProps<SVGSVGElement>>;
  body: string;
  end: ReactNode;
};

function Roles() {
  const t = useTranslations("landing.roles");
  const open = marketplaceEnabled();
  const passports = passportsEnabled();
  const link = (href: string, label: string) => (
    <Link href={href} className="inline-flex min-h-12 items-center font-semibold">
      {label}
    </Link>
  );
  const roles: Role[] = [
    { id: "worker", Icon: HelmetIcon, body: t("worker.body"), end: link("/login/", t("worker.action")) },
    { id: "mentor", Icon: ChecklistIcon, body: t("mentor.body"), end: link("/login/#mentor", t("mentor.action")) },
    {
      id: "customer",
      Icon: HouseIcon,
      body: t(passports ? "customer.body" : "customer.bodyLater"),
      end: open ? (
        link("/login/#customer", t("customer.action"))
      ) : (
        <p className="inline-block rounded-md bg-ink/6 px-3 py-2 text-sm font-semibold">{t("customer.afterPilot")}</p>
      ),
    },
  ];

  return (
    <section aria-labelledby="home-roles" className="border-t border-line">
      <div className={`${WIDTH} py-14 lg:py-20`}>
        <h2 id="home-roles" className="text-xl">
          {t("title")}
        </h2>
        {/* Roles, not steps: side by side and never numbered. */}
        <div className="mt-8 grid md:grid-cols-3 md:divide-x md:divide-line">
          {roles.map(({ id, Icon, body, end }) => (
            <article
              key={id}
              className="flex flex-col border-t border-line py-7 first:border-t-0 first:pt-0 md:border-t-0 md:px-8 md:py-0 md:first:ps-0 md:last:pe-0"
            >
              <Icon className="size-9 text-ink" />
              <h3 className="mt-3 text-lg wrap-break-word">{t(`${id}.title`)}</h3>
              <p className="mt-2 max-w-[40ch] flex-1 text-muted">{body}</p>
              <div className="mt-4">{end}</div>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}

const PROMISES = [
  { id: "signed", Icon: SealIcon },
  { id: "counts", Icon: TallyIcon },
  { id: "choice", Icon: EyeIcon },
  { id: "signal", Icon: SignalIcon },
] as const;

function Trust() {
  const t = useTranslations("landing.trust");
  const passports = passportsEnabled();
  return (
    <section aria-labelledby="home-trust" className="border-y border-line bg-surface">
      <div className={`${WIDTH} grid gap-8 py-14 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)] lg:gap-16 lg:py-20`}>
        <div>
          <h2 id="home-trust" className="max-w-[18ch] text-xl">
            {t(passports ? "title" : "titleLater")}
          </h2>
          {!passports && <p className="mt-3 max-w-[30ch] text-muted">{t("later")}</p>}
        </div>
        <dl className="border-t border-line">
          {PROMISES.map(({ id, Icon }) => (
            <div key={id} className="grid gap-1.5 border-b border-line py-5 sm:grid-cols-[15rem_minmax(0,1fr)] sm:gap-6">
              <dt className="flex items-start gap-3 font-display text-lg font-bold">
                <Icon className="mt-0.5 size-6 shrink-0" />
                {t(`${id}.term`)}
              </dt>
              <dd className="ms-9 text-muted sm:ms-0">{t(`${id}.body`)}</dd>
            </div>
          ))}
        </dl>
      </div>
    </section>
  );
}

function Footer() {
  const t = useTranslations("landing");
  const tCommon = useTranslations("common");
  const tLogin = useTranslations("login");
  const links = [
    { href: "/verify/", label: t("verify") },
    { href: "/login/", label: t("login") },
    { href: "/login/#staff", label: tLogin("staff") },
  ];
  return (
    // Pipe blue is 2.5:1 on slate: the focus ring here is helmet yellow.
    <footer className="bg-foot text-on-foot [--color-focus:var(--color-helmet)]">
      <div className={`${WIDTH} flex flex-col gap-6 py-10 md:flex-row md:items-end md:justify-between`}>
        <div>
          <p className="flex items-center gap-2.5 font-display text-xl font-extrabold">
            <BridgeMark className="size-8 shrink-0" />
            {tCommon("appName")}
          </p>
          <p className="mt-2 font-semibold">{tCommon("tagline")}</p>
          <p className="text-sm opacity-85">{t("footer.about")}</p>
        </div>
        <nav aria-label={t("footer.links")}>
          <ul className="flex flex-wrap gap-x-6">
            {links.map(({ href, label }) => (
              <li key={href}>
                <Link href={href} className="inline-flex min-h-12 min-w-12 items-center font-semibold text-on-foot underline-offset-4">
                  {label}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
      </div>
    </footer>
  );
}
