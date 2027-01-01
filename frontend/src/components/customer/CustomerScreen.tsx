"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { Suspense, useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { customerApi, type CustomerApi, type Rating } from "@/lib/api/customer";
import { marketplaceEnabled } from "@/lib/marketplaceEnabled";
import { useServices, useStoredSession } from "@/lib/services";
import type { Session } from "@/lib/session/session";
import { AppHeader } from "../AppHeader";
import { LanguageToggle } from "../LanguageToggle";
import { Loading } from "../Loading";
import { RequireRole } from "../RequireRole";
import { buttonClass, compactButtonClass } from "../ui/Button";
import { StarIcon } from "../ui/icons";
import { Notice } from "../ui/Notice";
import { PageShell } from "../ui/PageShell";

/**
 * Every customer screen. With the marketplace closed (the pilot) it says booking
 * opens after the pilot and nothing else: no session read, no API call.
 */
export function CustomerGate({ children }: { children: ReactNode }) {
  if (!marketplaceEnabled()) return <AfterPilot />;
  return (
    <RequireRole role="CUSTOMER">
      <AppHeader />
      {/* A static export knows the query string only in the browser. */}
      <Suspense fallback={<Loading />}>{children}</Suspense>
    </RequireRole>
  );
}

function AfterPilot() {
  const t = useTranslations("customer.closed");
  const tLanding = useTranslations("landing");
  const tCommon = useTranslations("common");
  return (
    <PageShell title={t("title")} word="customer" actions={<LanguageToggle className={compactButtonClass("quiet")} />}>
      <Notice tone="info" className="mt-5">
        {tLanding("roles.customer.afterPilot")}
      </Notice>
      <Link href="/" className={`${buttonClass("secondary")} mt-8`}>
        {tCommon("backHome")}
      </Link>
    </PageShell>
  );
}

export type Customer = { session: Session; client: CustomerApi };

/** The signed-in customer and the API on their behalf; null while the session is read. */
export function useCustomer(): Customer | null {
  const { api } = useServices();
  const session = useStoredSession();
  return useMemo(() => (session ? { session, client: customerApi(api, session.userId) } : null), [api, session]);
}

export type Loaded<T> = { state: "loading" } | { state: "done"; data: T } | { state: "failed"; error: unknown };

/** Reads once `load` is given, and again on `retry`. Online-only: nothing is kept. */
export function useLoad<T>(load: (() => Promise<T>) | null): [Loaded<T>, () => void] {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{ attempt: number; load: unknown; loaded: Loaded<T> } | null>(null);

  useEffect(() => {
    if (!load) return;
    let current = true;
    load().then(
      (data) => current && setResult({ attempt, load, loaded: { state: "done", data } }),
      (error) => current && setResult({ attempt, load, loaded: { state: "failed", error } }),
    );
    return () => {
      current = false;
    };
  }, [load, attempt]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  const fresh = result && result.attempt === attempt && result.load === load;
  return [fresh ? result.loaded : { state: "loading" }, retry];
}

/** Five stars, filled to the nearest whole one. Decorative: the text beside them says the rating. */
export function Stars({ rating, className }: { rating: number; className?: string }) {
  const filled = Math.round(rating);
  return (
    <span className={`inline-flex shrink-0 gap-0.5 ${className ?? ""}`.trim()} aria-hidden="true">
      {[1, 2, 3, 4, 5].map((n) => (
        <StarIcon
          key={n}
          className={`size-4.5 ${n <= filled ? "fill-accent text-on-accent/70" : "text-field"}`}
          strokeWidth={1.5}
        />
      ))}
    </span>
  );
}

/** A worker's customer rating, or that they have none yet. */
export function RatingLine({ rating, large = false }: { rating: Rating | undefined; large?: boolean }) {
  const t = useTranslations("customer.worker");
  if (!rating) return null;
  if (rating.totalReviews === 0) return <p className="text-muted">{t("noReviews")}</p>;
  return (
    <p className={`flex flex-wrap items-center gap-x-2 gap-y-0.5 ${large ? "text-lg" : ""}`.trim()}>
      <Stars rating={rating.averageRating} className={large ? "[&>svg]:size-6" : undefined} />
      <strong className="font-semibold">{t("rating", { rating: rating.averageRating.toFixed(1) })}</strong>
      <span className="text-muted">{t("reviewCount", { count: rating.totalReviews })}</span>
    </p>
  );
}
