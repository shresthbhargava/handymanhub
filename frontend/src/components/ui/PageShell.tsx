"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import type { ReactNode } from "react";
import { BridgeMark } from "./icons";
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
      <BridgeMark className={small ? "size-7 shrink-0" : "size-8 shrink-0"} />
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

/** A screen: the bar with the name and actions, then the title and content. */
export function PageShell({ title, word, actions, wide = false, children }: PageShellProps) {
  const width = wide ? "max-w-5xl" : "max-w-2xl";
  return (
    <div className="ds min-h-dvh">
      <header className={`mx-auto flex max-w-5xl flex-wrap items-center gap-3 px-4 py-2 sm:px-6`}>
        <span className="me-auto">
          <Wordmark />
        </span>
        {actions}
      </header>
      <main className={`mx-auto ${width} px-4 pt-6 pb-16 sm:px-6`}>
        <ScreenWord word={word} tone="calm" />
        <h1 className="text-2xl font-extrabold wrap-break-word">{title}</h1>
        {children}
      </main>
    </div>
  );
}
