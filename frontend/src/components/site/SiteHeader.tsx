"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { LanguageToggle } from "@/components/LanguageToggle";
import { Button } from "@/components/ui/Button";
import { CloseIcon } from "@/components/ui/icons";
import { HSetuMark } from "./HSetuMark";
import { MenuIcon } from "./SiteIcons";
import { useSiteMessages } from "./useSiteMessages";

export type SiteAccount = { name: string; onLogout: () => void };

export function SiteHeader({ account, hideMobileLogin = false }: { account?: SiteAccount; hideMobileLogin?: boolean }) {
  const { s } = useSiteMessages();
  const tLanding = useTranslations("landing");
  const tCommon = useTranslations("common");
  const pathname = usePathname();
  const [menuOpen, setMenuOpen] = useState(false);

  useEffect(() => {
    if (!menuOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setMenuOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [menuOpen]);

  const navItems = [
    { href: "/workers/", label: s.nav.workers },
    { href: "/mentors/", label: s.nav.mentors },
    { href: "/customers/", label: s.nav.customers },
    { href: "/how-it-works/", label: s.nav.howItWorks },
    { href: "/about/", label: s.nav.about },
    { href: "/faq/", label: s.nav.faq },
  ];

  const isActive = (href: string) => pathname === href || pathname === href.slice(0, -1);

  return (
    <header className="site-header sticky top-0 z-40 w-full">
      <div className="mx-auto flex w-full max-w-[78rem] items-center gap-3 px-4 py-2 sm:px-8">
        <Link href="/" className="me-auto flex shrink-0 items-center gap-3 text-limewash no-underline">
          <HSetuMark className="size-8 shrink-0" />
          <span className="leading-none">
            <span className="site-display block text-lg font-bold tracking-tight text-limewash">
              {tCommon("appName")}
            </span>
          </span>
        </Link>

        <nav aria-label={s.nav.label} className="hidden items-center gap-1 lg:flex">
          {navItems.map(({ href, label }) => {
            const active = isActive(href);
            return (
              <Link
                key={href}
                href={href}
                aria-current={active ? "page" : undefined}
                className={
                  "inline-flex min-h-12 items-center rounded-md px-3 text-sm font-semibold whitespace-nowrap no-underline transition-colors " +
                  (active
                    ? "bg-[#22201c] text-[#dfbc6d]"
                    : "text-[#f4f1ea]/80 hover:bg-[#1c1a17] hover:text-[#f4f1ea]")
                }
              >
                {label}
              </Link>
            );
          })}
        </nav>

        <div className="flex items-center gap-2">
          <LanguageToggle className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[#38342d] px-3 text-sm font-semibold text-[#f4f1ea] hover:border-[#c59a3d] hover:text-[#dfbc6d]" />
          {account ? (
            <div className="hidden items-center gap-2 sm:flex">
              <span className="text-sm text-[#a69f93]">{tLanding("signedInAs", { name: account.name })}</span>
              <Button variant="secondary" size="compact" onClick={account.onLogout}>
                {tCommon("logout")}
              </Button>
            </div>
          ) : (
            <Link
              href="/login/"
              className={`ed-btn-primary !min-h-11 !px-4 text-sm whitespace-nowrap ${hideMobileLogin ? "max-sm:hidden" : ""}`}
            >
              {s.nav.login}
            </Link>
          )}
          <button
            type="button"
            aria-expanded={menuOpen}
            aria-controls="site-mobile-menu"
            aria-label={menuOpen ? s.nav.closeMenu : s.nav.menu}
            onClick={() => setMenuOpen((prev) => !prev)}
            className="inline-flex min-h-11 min-w-11 items-center justify-center rounded-md border border-[#38342d] text-[#f4f1ea] hover:border-[#c59a3d] lg:hidden"
          >
            {menuOpen ? <CloseIcon className="size-6" /> : <MenuIcon className="size-6" />}
          </button>
        </div>
      </div>

      {menuOpen && (
        <div
          id="site-mobile-menu"
          className="border-t border-[#2c2a26] bg-[#0e0e0d] px-4 pt-3 pb-6 sm:px-8 lg:hidden"
        >
          <nav aria-label={s.nav.label}>
            <ul className="divide-y divide-[#2c2a26]">
              <li>
                <Link
                  href="/"
                  onClick={() => setMenuOpen(false)}
                  className="flex min-h-12 items-center font-semibold text-[#f4f1ea] no-underline"
                >
                  {s.nav.home}
                </Link>
              </li>
              {navItems.map(({ href, label }) => (
                <li key={href}>
                  <Link
                    href={href}
                    aria-current={isActive(href) ? "page" : undefined}
                    onClick={() => setMenuOpen(false)}
                    className={
                      "flex min-h-12 items-center font-semibold no-underline " +
                      (isActive(href) ? "text-[#dfbc6d]" : "text-[#f4f1ea]")
                    }
                  >
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>

          <div className="mt-4 grid gap-3">
            {account ? (
              <>
                <p className="text-sm text-[#a69f93]">{tLanding("signedInAs", { name: account.name })}</p>
                <Button
                  variant="secondary"
                  onClick={() => {
                    setMenuOpen(false);
                    account.onLogout();
                  }}
                >
                  {tCommon("logout")}
                </Button>
              </>
            ) : (
              <>
                <Link
                  href="/login/"
                  onClick={() => setMenuOpen(false)}
                  className="ed-btn-primary w-full"
                >
                  {s.nav.login}
                </Link>
                <Link
                  href="/verify/"
                  onClick={() => setMenuOpen(false)}
                  className="ed-btn-outline-dark w-full"
                >
                  {s.nav.verify}
                </Link>
              </>
            )}
          </div>
        </div>
      )}
    </header>
  );
}
