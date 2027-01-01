"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import type { ReactNode } from "react";
import { LogoMark } from "./LogoMark";
import { ScreenWord, type ScreenWordKey } from "./ScreenWord";

/** The name and mark, leading home. `small` in the signed-in screens' bar. */
export function Wordmark({ small = false }: { small?: boolean }) {
  const t = useTranslations("common");
  return (
    <Link
      href="/"
      className={
        "-mx-1 inline-flex min-h-12 items-center rounded-md px-1 font-display font-extrabold text-ink no-underline " +
        (small ? "gap-2 text-lg" : "gap-2.5 text-xl")
      }
    >
      <LogoMark size={small ? 28 : 32} className="shrink-0" />
      <span>{t("appName")}</span>
    </Link>
  );
}

type PageShellProps = {
  title: string;
  /** The giant faint word behind this screen. */
  word: ScreenWordKey;
  /** Beside the name: the language, logging out. */
  actions?: ReactNode;
  /** A page laid out in columns on wide screens, such as the login. */
  wide?: boolean;
  children: ReactNode;
};

/**
 * A screen: the dark band with the name, the actions and the title, then the
 * content on the cream under it.
 */
export function PageShell({ title, word, actions, wide = false, children }: PageShellProps) {
  const width = wide ? "max-w-5xl" : "max-w-2xl";
  return (
    <div className="ds min-h-dvh">
      <header data-screen-band="" className="band-dark band-top bg-page">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-3 px-4 py-2 sm:px-6">
          <span className="me-auto">
            <Wordmark />
          </span>
          {actions}
        </div>
      </header>
      <main data-screen-body="" className={`mx-auto ${width} px-4 pb-16 sm:px-6`}>
        <ScreenWord word={word} tone="calm" />
        {/* Screen's BAND, written out: the login need not load the signed-in screens' parts. */}
        <div data-screen-band="" className="screen-band band-dark col-span-full mb-6 pt-3 pb-6 sm:pt-4 sm:pb-8">
          <h1 className="text-2xl font-extrabold wrap-break-word sm:pt-2">{title}</h1>
        </div>
        {children}
      </main>
    </div>
  );
}
