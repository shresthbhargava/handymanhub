"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { LanguageToggle } from "@/components/LanguageToggle";
import { LogoMark } from "@/components/ui/LogoMark";
import { useSiteMessages } from "./useSiteMessages";

export function SiteFooter() {
  const { s } = useSiteMessages();
  const tCommon = useTranslations("common");

  const siteLinks = [
    { href: "/", label: s.nav.home },
    { href: "/how-it-works/", label: s.nav.howItWorks },
    { href: "/workers/", label: s.nav.workers },
    { href: "/mentors/", label: s.nav.mentors },
    { href: "/customers/", label: s.nav.customers },
    { href: "/about/", label: s.nav.about },
    { href: "/faq/", label: s.nav.faq },
  ];

  const appLinks = [
    { href: "/login/", label: s.nav.login },
    { href: "/verify/", label: s.nav.verify },
    { href: "/login/#mentor", label: s.nav.mentors },
    { href: "/login/#staff", label: s.footer.staff },
  ];

  return (
    <footer className="site-dark relative isolate overflow-clip">
      <div className="mx-auto w-full max-w-[78rem] px-4 pt-14 pb-10 sm:px-8 lg:pt-20">
        <div className="grid gap-10 lg:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)_minmax(0,1fr)] lg:gap-12">
          <div className="space-y-4">
            <p className="site-display flex items-center gap-3 text-xl font-bold text-[#f4f1ea]">
              <LogoMark size={36} className="shrink-0" />
              <span>{tCommon("appName")}</span>
            </p>
            <p className="max-w-[38ch] text-base font-semibold text-[#f4f1ea]">{tCommon("tagline")}</p>
            <p className="max-w-[44ch] w-fit rounded-md bg-[#c59a3d]/15 px-4 py-3 text-sm font-semibold text-[#f4f1ea]">
              {s.footer.experimental}
            </p>
            <p className="max-w-[46ch] text-sm text-[#a69f93]">{s.footer.pilotNote}</p>
            <p className="max-w-[46ch] text-sm text-[#a69f93]">{s.footer.photosNote}</p>
          </div>

          <nav aria-label={s.footer.siteGroup}>
            <h2 className="text-sm font-semibold text-[#a69f93]">{s.footer.siteGroup}</h2>
            <ul className="mt-3 grid grid-cols-2 gap-x-4 lg:grid-cols-1">
              {siteLinks.map(({ href, label }) => (
                <li key={href}>
                  <Link
                    href={href}
                    className="inline-flex min-h-11 items-center font-semibold text-[#f4f1ea] no-underline hover:text-[#dfbc6d]"
                  >
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>

          <nav aria-label={s.footer.appGroup}>
            <h2 className="text-sm font-semibold text-[#a69f93]">{s.footer.appGroup}</h2>
            <ul className="mt-3">
              {appLinks.map(({ href, label }) => (
                <li key={href}>
                  <Link
                    href={href}
                    className="inline-flex min-h-11 items-center font-semibold text-[#f4f1ea] no-underline hover:text-[#dfbc6d]"
                  >
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        </div>

        <div aria-hidden="true" className="mt-10 overflow-clip select-none">
          <p className="site-display text-[clamp(3.2rem,13vw,11rem)] leading-[0.86] font-bold tracking-[-0.045em] text-[#f4f1ea]/5">
            HunarSetu
          </p>
        </div>

        <div className="mt-6 flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
          <p className="text-sm text-[#a69f93]">{s.footer.builtFor}</p>
          <LanguageToggle className="inline-flex min-h-11 items-center gap-2 self-start rounded-md border border-[#38342d] px-4 text-sm font-semibold text-[#f4f1ea] hover:border-[#c59a3d] hover:text-[#dfbc6d] sm:self-auto" />
        </div>
      </div>
    </footer>
  );
}
