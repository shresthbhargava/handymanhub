"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import type { ComponentType, ReactNode, SVGProps } from "react";
import {
  ChecklistIcon,
  EyeIcon,
  HelmetIcon,
  HouseIcon,
  SealIcon,
  SignalIcon,
  TallyIcon,
} from "@/components/ui/icons";
import { LivingCanvas } from "@/components/site/LivingCanvas";
import { PassportCard3D } from "@/components/site/PassportCard3D";
import type { SiteAccount } from "@/components/site/SiteHeader";
import { SiteShell } from "@/components/site/SiteShell";
import { TradePhotoPlate } from "@/components/site/TradePhotoPlate";
import { useSiteMessages } from "@/components/site/useSiteMessages";
import { marketplaceEnabled } from "@/lib/marketplaceEnabled";
import { passportsEnabled } from "@/lib/passport/enabled";

const WIDTH = "mx-auto w-full max-w-[78rem] px-4 sm:px-8";

/**
 * Flagship Obsidian & Terracotta homepage — zero grids, zero interactive crypto
 * lab on the consumer surface, preserving all `page.test.tsx` contracts.
 */
export function HomePage({ account }: { account?: SiteAccount }) {
  return (
    <SiteShell account={account} hideMobileLogin={!account}>
      <Hero account={account} />
      <EditorialTradeStrip />
      <Roles />
      <Trust />
      <ClosingBand />
    </SiteShell>
  );
}

function Hero({ account }: { account?: SiteAccount }) {
  const t = useTranslations("landing");
  const { s } = useSiteMessages();
  const passports = passportsEnabled();

  return (
    <section
      aria-labelledby="home-title"
      className="site-dark relative isolate overflow-hidden"
    >
      <div className="absolute inset-0 -z-10">
        <TradePhotoPlate
          name="hero-hands-wiring"
          alt={s.photos.heroWiring}
          width={1600}
          height={900}
          priority
          sizes="100vw"
          className="h-full w-full"
          imgClassName="object-center lg:object-right"
        />
        <div aria-hidden="true" className="site-hero-scrim absolute inset-0" />
      </div>

      <LivingCanvas tone="dark" className="-z-10 opacity-65" />

      <div
        className={`${WIDTH} grid min-h-[min(86svh,54rem)] items-center gap-12 pt-12 pb-16 lg:grid-cols-[minmax(0,1.2fr)_minmax(0,0.8fr)] lg:gap-14 lg:pt-16 lg:pb-20`}
      >
        <div className="max-w-[44rem]">
          <h1 id="home-title" className="site-display site-hero-title text-[#f4f1ea]">
            {t("title")}
          </h1>
          <p className="site-lead mt-6 max-w-[44ch] text-[#f4f1ea]/85">
            {t(passports ? "lead" : "leadLater")}
          </p>

          <div className="mt-9 flex flex-wrap gap-3.5">
            {!account && (
              <Link href="/login/" className="ed-btn-primary px-7 text-lg">
                {t("login")}
              </Link>
            )}
            <Link href="/verify/" className="ed-btn-outline-dark px-7 text-lg">
              {t("verify")}
            </Link>
          </div>

          {!passports && (
            <p className="mt-7 max-w-[44ch] border-s-2 border-[#c59a3d] ps-3.5 text-sm font-semibold text-[#f4f1ea]/85">
              {t("passportsLater")}
            </p>
          )}
          {account && !marketplaceEnabled() && (
            <p className="mt-4 max-w-[44ch] border-s-2 border-[#c59a3d] ps-3.5 text-sm font-semibold text-[#f4f1ea]/85">
              {t("roles.customer.afterPilot")}
            </p>
          )}
        </div>

        <div className="flex justify-center lg:justify-end">
          <PassportCard3D />
        </div>
      </div>

      <div aria-hidden="true" className="ed-brass-horizon" />
    </section>
  );
}

function EditorialTradeStrip() {
  const { s } = useSiteMessages();
  const trades = [
    s.home.trades.electrical,
    s.home.trades.plumbing,
    s.home.trades.masonry,
    s.home.trades.carpentry,
    s.home.trades.painting,
    s.home.trades.cleaning,
  ];

  return (
    <section className="site-draft-grid relative isolate overflow-hidden border-b border-line">
      <div aria-hidden="true" className="ed-arches-light pointer-events-none absolute inset-0 -z-10" />
      <LivingCanvas tone="light" className="-z-10 opacity-45" />

      <div className={`${WIDTH} grid items-center gap-10 py-16 lg:grid-cols-[minmax(0,1.08fr)_minmax(0,0.92fr)] lg:gap-16 lg:py-24`}>
        <div>
          <div className="overflow-hidden rounded-lg border border-line bg-[#0e0e0d] shadow-badge">
            <TradePhotoPlate
              name="trade-plumbing"
              alt={s.photos.plumbing}
              width={960}
              height={720}
              sizes="(max-width: 1023px) 100vw, 55vw"
              className="aspect-[4/3] w-full"
            />
          </div>
          <div className="mt-4 flex flex-wrap gap-x-5 gap-y-2 text-sm font-semibold text-ink">
            {trades.map((trade) => (
              <span key={trade} className="border-s-2 border-[#c84b2a] ps-2.5">
                {trade}
              </span>
            ))}
          </div>
        </div>

        <div>
          <p className="text-sm font-semibold text-[#c84b2a]">{s.home.editorialTag}</p>
          <h2 className="site-display site-h2 mt-3 text-ink">{s.home.editorialTitle}</h2>
          <p className="site-lead mt-5 max-w-[44ch] text-muted">{s.home.editorialBody}</p>
          <div className="mt-8 flex flex-wrap gap-3.5">
            <Link href="/how-it-works/" className="ed-btn-obsidian">
              {s.home.editorialLink}
            </Link>
            <Link href="/about/" className="ed-btn-outline-light">
              {s.home.readAbout}
            </Link>
          </div>
        </div>
      </div>
    </section>
  );
}

type Role = {
  id: "worker" | "mentor" | "customer";
  Icon: ComponentType<SVGProps<SVGSVGElement>>;
  body: string;
  learnHref: string;
  learnLabel: string;
  end: ReactNode;
};

function Roles() {
  const t = useTranslations("landing.roles");
  const { s } = useSiteMessages();
  const open = marketplaceEnabled();
  const passports = passportsEnabled();

  const link = (href: string, label: string) => (
    <Link href={href} className="ed-btn-obsidian text-sm">
      {label}
    </Link>
  );

  const roles: Role[] = [
    {
      id: "worker",
      Icon: HelmetIcon,
      body: t("worker.body"),
      learnHref: "/workers/",
      learnLabel: s.home.learnMoreWorker,
      end: link("/login/", t("worker.action")),
    },
    {
      id: "mentor",
      Icon: ChecklistIcon,
      body: t("mentor.body"),
      learnHref: "/mentors/",
      learnLabel: s.home.learnMoreMentor,
      end: link("/login/#mentor", t("mentor.action")),
    },
    {
      id: "customer",
      Icon: HouseIcon,
      body: t(passports ? "customer.body" : "customer.bodyLater"),
      learnHref: "/customers/",
      learnLabel: s.home.learnMoreCustomer,
      end: open ? (
        link("/login/#customer", t("customer.action"))
      ) : (
        <p className="inline-block rounded-md border border-line bg-surface px-3 py-2 text-sm font-semibold text-ink">
          {t("customer.afterPilot")}
        </p>
      ),
    },
  ];

  return (
    <section aria-labelledby="home-roles" className="ed-linen relative isolate overflow-hidden border-b border-line">
      <div aria-hidden="true" className="ed-arches-light pointer-events-none absolute inset-0 -z-10" />
      <div className={`${WIDTH} py-16 lg:py-24`}>
        <h2 id="home-roles" className="site-display site-h2 max-w-[20ch] text-ink">
          {t("title")}
        </h2>

        {/* Unnumbered role columns preserving page.test.tsx contract */}
        <div className="mt-10 grid border-t border-line md:grid-cols-3 md:divide-x md:divide-line">
          {roles.map(({ id, Icon, body, learnHref, learnLabel, end }) => (
            <article
              key={id}
              className="flex flex-col border-b border-line py-8 md:border-b-0 md:px-8 md:py-10 md:first:ps-0 md:last:pe-0"
            >
              <span className="inline-flex size-12 items-center justify-center rounded-md border border-ink bg-surface text-ink">
                <Icon className="size-6 shrink-0" />
              </span>
              <h3 className="site-display site-h3 mt-5 text-ink">{t(`${id}.title`)}</h3>
              <p className="mt-3 max-w-[38ch] flex-1 text-muted">{body}</p>
              <div className="mt-6 flex flex-col items-start gap-2">
                {end}
                <Link
                  href={learnHref}
                  className="inline-flex min-h-11 items-center text-sm font-semibold text-[#a93e21] underline-offset-4 hover:underline"
                >
                  {learnLabel}
                </Link>
              </div>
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
  const { s } = useSiteMessages();
  const passports = passportsEnabled();

  return (
    <section aria-labelledby="home-trust" className="site-dark relative isolate overflow-hidden border-b border-[#2c2a26]">
      <div aria-hidden="true" className="ed-arches-dark pointer-events-none absolute inset-0 -z-10 opacity-30" />
      <div className={`${WIDTH} grid gap-10 py-16 lg:grid-cols-[minmax(0,0.95fr)_minmax(0,1.55fr)] lg:gap-16 lg:py-24`}>
        <div>
          <h2 id="home-trust" className="site-display site-h2 max-w-[16ch] text-[#f4f1ea]">
            {t(passports ? "title" : "titleLater")}
          </h2>
          {!passports && <p className="site-lead mt-4 max-w-[34ch] text-[#a69f93]">{t("later")}</p>}
          <div className="mt-7 flex flex-wrap gap-3">
            <Link href="/faq/" className="ed-btn-outline-dark">
              {s.home.readFaq}
            </Link>
          </div>
        </div>

        <dl className="border-t border-[#2c2a26]">
          {PROMISES.map(({ id, Icon }) => (
            <div
              key={id}
              className="grid gap-2 border-b border-[#2c2a26] py-6 sm:grid-cols-[16rem_minmax(0,1fr)] sm:gap-8"
            >
              <dt className="site-display flex items-start gap-3 text-lg font-bold text-[#f4f1ea]">
                <Icon className="mt-0.5 size-6 shrink-0 text-[#c59a3d]" />
                <span>{t(`${id}.term`)}</span>
              </dt>
              <dd className="ms-9 max-w-[54ch] text-[#a69f93] sm:ms-0">{t(`${id}.body`)}</dd>
            </div>
          ))}
        </dl>
      </div>
    </section>
  );
}

function ClosingBand() {
  const { s } = useSiteMessages();
  return (
    <section className="site-draft-grid relative isolate overflow-hidden">
      <div aria-hidden="true" className="ed-arches-light pointer-events-none absolute inset-0 -z-10" />
      <div className={`${WIDTH} flex flex-col gap-6 py-16 lg:flex-row lg:items-end lg:justify-between lg:py-24`}>
        <div className="max-w-[44rem]">
          <h2 className="site-display site-h2 text-ink">{s.home.closingTitle}</h2>
          <p className="site-lead mt-4 max-w-[44ch] text-muted">{s.home.closingBody}</p>
        </div>
        <div className="flex flex-wrap gap-3">
          <Link href="/how-it-works/" className="ed-btn-obsidian px-7">
            {s.nav.howItWorks}
          </Link>
          <Link href="/login/" className="ed-btn-outline-light px-7">
            {s.home.closingLogin}
          </Link>
        </div>
      </div>
    </section>
  );
}
