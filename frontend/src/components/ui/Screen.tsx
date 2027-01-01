"use client";

import Link from "next/link";
import {
  Children,
  cloneElement,
  Fragment,
  isValidElement,
  type ComponentType,
  type ReactElement,
  type ReactNode,
  type SVGProps,
} from "react";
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

/** The dark band at the top of a screen, under the app's header: full width, its content in the column. */
const BAND = "screen-band band-dark col-span-full pt-3 pb-6 sm:pt-4 sm:pb-8";

/** The children in order, with fragments opened up (a screen's `header` may be one). */
function flatten(children: ReactNode, prefix = ""): ReactNode[] {
  return Children.toArray(children).flatMap((child) => {
    if (!isValidElement(child)) return [child];
    const key = `${prefix}${child.key ?? ""}`;
    if (child.type === Fragment) return flatten((child as ReactElement<{ children?: ReactNode }>).props.children, key);
    return [prefix ? cloneElement(child, { key }) : child];
  });
}

/** What a screen's head is made of. */
const HEAD: unknown[] = [BackLink, Title, ScreenHead];

/**
 * A screen's head and the rest: the back link and title it starts with go in
 * the dark band, the rest on the cream under it.
 */
function splitHead(children: ReactNode): [ReactNode[], ReactNode[]] {
  const all = flatten(children);
  let end = 0;
  while (end < all.length && isValidElement(all[end]) && HEAD.includes((all[end] as ReactElement).type)) end++;
  return [all.slice(0, end), all.slice(end)];
}

/**
 * The content of a signed-in screen, under the app's header. Its head (a
 * BackLink, a Title or a ScreenHead it starts with) goes in the dark band,
 * which continues the header's; everything after it sits on the cream.
 * The rest stay the main's own children, as the screens and tests expect.
 */
export function Screen({ word, wide = false, className, children }: ScreenProps) {
  const width = wide ? "max-w-5xl" : "max-w-2xl";
  const [head, body] = splitHead(children);
  return (
    <main
      data-screen-body=""
      className={`ds mx-auto w-full ${width} px-4 pb-20 sm:px-6 ${head.length ? "" : "pt-4 sm:pt-8"} ${className ?? ""}`
        .replace(/\s+/g, " ")
        .trim()}
    >
      <ScreenWord word={word} />
      {head.length > 0 && (
        <div data-screen-band="" className={`${BAND} mb-6`}>
          {head}
        </div>
      )}
      {body}
    </main>
  );
}

/**
 * The part of a screen's head that is not just its back link and title, such
 * as a title with a button beside it: it goes in the dark band with them.
 */
export function ScreenHead({ className, children }: { className?: string; children: ReactNode }) {
  return className ? <div className={className}>{children}</div> : <>{children}</>;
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
