"use client";

import Link from "next/link";
import type { ComponentType, ReactNode, SVGProps } from "react";
import { ChevronLeftIcon } from "./icons";
import { ScreenWord, type ScreenWordKey } from "./ScreenWord";

type ScreenProps = {
  /** The giant faint word behind this screen. */
  word: ScreenWordKey;
  /** A screen with a table or columns: the admin's lists. */
  wide?: boolean;
  className?: string;
  children: ReactNode;
};

/** The content of a signed-in screen, under the app's header. */
export function Screen({ word, wide = false, className, children }: ScreenProps) {
  const width = wide ? "max-w-5xl" : "max-w-2xl";
  return (
    <main className={`ds mx-auto w-full ${width} px-4 pt-4 pb-20 sm:px-6 sm:pt-8 ${className ?? ""}`.trim()}>
      <ScreenWord word={word} />
      {children}
    </main>
  );
}

/** A screen's one h1. */
export function Title({ id, children, className }: { id?: string; children: ReactNode; className?: string }) {
  return (
    <h1 id={id} className={`mt-2 text-xl font-extrabold wrap-break-word sm:text-2xl ${className ?? ""}`.trim()}>
      {children}
    </h1>
  );
}

/** The way back to the screen this one was opened from, above its title. */
export function BackLink({ href, children }: { href: string; children: ReactNode }) {
  return (
    <Link
      href={href}
      className="-ms-2 inline-flex min-h-12 min-w-12 items-center gap-1 rounded-md ps-1 pe-3 font-semibold text-link no-underline hover:underline"
    >
      <ChevronLeftIcon className="size-5 shrink-0" />
      {children}
    </Link>
  );
}

/** A part of a screen with its own h2. */
export function Section({
  id,
  title,
  className,
  children,
}: {
  id: string;
  title: ReactNode;
  className?: string;
  children: ReactNode;
}) {
  return (
    <section aria-labelledby={id} className={`mt-10 ${className ?? ""}`.trim()}>
      <h2 id={id} className="text-lg font-bold">
        {title}
      </h2>
      {children}
    </section>
  );
}

/** Lists are plain rows between rules, not cards. */
export const ROWS = "divide-y divide-line border-y border-line";
export const ROW = "py-4";

/** A link to another of the user's screens, as one row of a list: an icon and what it opens. */
export function NavRow({
  href,
  Icon,
  children,
}: {
  href: string;
  Icon: ComponentType<SVGProps<SVGSVGElement>>;
  children: ReactNode;
}) {
  return (
    <Link
      href={href}
      className="group flex min-h-16 items-center gap-4 py-2 font-display text-lg font-bold text-ink no-underline"
    >
      <span className="grid size-11 shrink-0 place-items-center rounded-md bg-ink/6 text-ink group-hover:bg-accent group-hover:text-on-accent">
        <Icon className="size-6" />
      </span>
      <span className="min-w-0 flex-1 group-hover:underline group-hover:underline-offset-4">{children}</span>
    </Link>
  );
}
