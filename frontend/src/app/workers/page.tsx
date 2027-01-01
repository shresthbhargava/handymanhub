"use client";

import Link from "next/link";
import { CheckCircleIcon, ClockIcon, EyeIcon, LockIcon, SignalIcon } from "@/components/ui/icons";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteReveal } from "@/components/site/SiteReveal";
import { SiteShell } from "@/components/site/SiteShell";
import { TradePhotoPlate } from "@/components/site/TradePhotoPlate";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function WorkersPage() {
  const { s } = useSiteMessages();

  return (
    <SiteShell>
      {/* Full-bleed photography hero */}
      <section className="site-dark relative isolate overflow-clip">
        <div className="absolute inset-0 -z-10">
          <TradePhotoPlate
            name="hero-hands-wiring"
            alt={s.photos.heroWiring}
            width={1600}
            height={900}
            priority
            sizes="100vw"
            className="h-full w-full"
          />
          <div aria-hidden="true" className="site-hero-scrim absolute inset-0" />
        </div>
        <SectionWord word={s.bgWords.workers.hero} tone="photo" align="end" place="bottom" />
        <div className={`${WIDTH} flex min-h-[min(62svh,38rem)] flex-col justify-center py-14 lg:py-20`}>
          <h1 className="site-display site-h1 max-w-[16ch] text-limewash">{s.workers.title}</h1>
          <p className="site-lead mt-5 max-w-[42ch] text-limewash/90">{s.workers.lead}</p>
          <div className="mt-8 flex flex-wrap gap-3">
            <Link href="/login/" className="ed-btn-primary px-7 text-lg">
              {s.workers.cta}
            </Link>
          </div>
        </div>
      </section>

      {/* Weak-signal outbox band */}
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.workers.offline} align="start" place="bottom" />
        <div className={`${WIDTH} grid items-center gap-10 py-14 lg:grid-cols-[minmax(0,0.85fr)_minmax(0,1.15fr)] lg:gap-16 lg:py-20`}>
          <SiteReveal>
            <div className="mx-auto max-w-sm overflow-hidden rounded-[1.75rem] border-[6px] border-site-slate bg-surface shadow-badge">
              <div className="flex items-center justify-between bg-site-slate px-4 py-3 text-sm font-semibold text-limewash">
                <span>{s.workers.queueTitle}</span>
                <SignalIcon className="size-4 text-helmet" />
              </div>
              <div className="space-y-2 p-3">
                <div className="flex items-start justify-between gap-3 rounded-lg bg-[#f4f1ea] px-3 py-3">
                  <div>
                    <p className="font-semibold text-ink">{s.workers.queueItem1}</p>
                    <p className="mt-0.5 text-sm text-muted">{s.workers.queueItem1State}</p>
                  </div>
                  <ClockIcon className="mt-1 size-5 shrink-0 text-ink" />
                </div>
                <div className="flex items-start justify-between gap-3 rounded-lg bg-[#f4f1ea] px-3 py-3">
                  <div>
                    <p className="font-semibold text-ink">{s.workers.queueItem2}</p>
                    <p className="mt-0.5 text-sm text-ok">{s.workers.queueItem2State}</p>
                  </div>
                  <CheckCircleIcon className="mt-1 size-5 shrink-0 text-ok" />
                </div>
              </div>
            </div>
          </SiteReveal>

          <SiteReveal delay={0.08}>
            <h2 className="site-display site-h2 text-ink">{s.workers.offlineTitle}</h2>
            <p className="site-lead mt-4 max-w-[46ch] text-muted">{s.workers.offlineBody}</p>
            <ul className="mt-6 space-y-3">
              {[s.workers.offlinePoints.p1, s.workers.offlinePoints.p2, s.workers.offlinePoints.p3].map((point) => (
                <li key={point} className="flex items-start gap-3 text-base text-ink">
                  <CheckCircleIcon className="mt-1 size-5 shrink-0 text-ok" />
                  <span>{point}</span>
                </li>
              ))}
            </ul>
          </SiteReveal>
        </div>
      </section>

      {/* Asymmetric documentary photo mosaic (not uniform cards) */}
      <section className="ed-linen relative isolate overflow-clip">
        <SectionWord word={s.bgWords.workers.trades} align="end" place="top" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 max-w-[20ch] text-ink">{s.workers.tradesTitle}</h2>
          <p className="site-lead mt-3 max-w-[46ch] text-muted">{s.workers.tradesLead}</p>

          <div className="mt-10 grid gap-5 md:grid-cols-12">
            <figure className="md:col-span-7">
              <TradePhotoPlate
                name="trade-masonry"
                alt={s.photos.masonry}
                width={960}
                height={720}
                sizes="(max-width: 767px) 100vw, 58vw"
                className="aspect-[4/3] w-full rounded-lg"
              />
              <figcaption className="mt-2.5 text-sm font-semibold text-ink">{s.home.trades.masonry}</figcaption>
            </figure>

            <figure className="md:col-span-5">
              <TradePhotoPlate
                name="trade-painting"
                alt={s.photos.painting}
                width={800}
                height={1067}
                sizes="(max-width: 767px) 100vw, 40vw"
                className="aspect-[3/4] w-full rounded-lg md:aspect-[4/5]"
              />
              <figcaption className="mt-2.5 text-sm font-semibold text-ink">{s.home.trades.painting}</figcaption>
            </figure>

            <figure className="md:col-span-5">
              <TradePhotoPlate
                name="trade-carpentry"
                alt={s.photos.carpentry}
                width={960}
                height={720}
                sizes="(max-width: 767px) 100vw, 40vw"
                className="aspect-[4/3] w-full rounded-lg"
              />
              <figcaption className="mt-2.5 text-sm font-semibold text-ink">{s.home.trades.carpentry}</figcaption>
            </figure>

            <figure className="md:col-span-7">
              <TradePhotoPlate
                name="trade-plumbing"
                alt={s.photos.plumbing}
                width={960}
                height={720}
                sizes="(max-width: 767px) 100vw, 58vw"
                className="aspect-[4/3] w-full rounded-lg"
              />
              <figcaption className="mt-2.5 text-sm font-semibold text-ink">
                {s.home.trades.plumbing} · {s.home.trades.electrical} · {s.home.trades.cleaning}
              </figcaption>
            </figure>
          </div>
        </div>
      </section>

      {/* Dark slate privacy & consent promise */}
      <section className="site-dark relative isolate overflow-clip">
        <SectionWord word={s.bgWords.workers.privacy} tone="dark" align="start" place="bottom" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 text-on-foot">{s.workers.privacyTitle}</h2>
          <dl className="mt-10 grid gap-8 md:grid-cols-3 md:gap-10">
            <div>
              <dt className="site-display flex items-start gap-2.5 text-lg font-bold text-on-foot">
                <LockIcon className="mt-0.5 size-6 shrink-0 text-helmet" />
                <span>{s.workers.privacy.noPhoto.term}</span>
              </dt>
              <dd className="mt-3 text-muted">{s.workers.privacy.noPhoto.body}</dd>
            </div>
            <div>
              <dt className="site-display flex items-start gap-2.5 text-lg font-bold text-on-foot">
                <EyeIcon className="mt-0.5 size-6 shrink-0 text-helmet" />
                <span>{s.workers.privacy.share.term}</span>
              </dt>
              <dd className="mt-3 text-muted">{s.workers.privacy.share.body}</dd>
            </div>
            <div>
              <dt className="site-display flex items-start gap-2.5 text-lg font-bold text-on-foot">
                <CheckCircleIcon className="mt-0.5 size-6 shrink-0 text-helmet" />
                <span>{s.workers.privacy.withdraw.term}</span>
              </dt>
              <dd className="mt-3 text-muted">{s.workers.privacy.withdraw.body}</dd>
            </div>
          </dl>

          <p className="mt-10 w-fit rounded-md bg-[#c59a3d]/15 px-4 py-3 text-sm font-semibold text-[#f4f1ea]">
            {s.workers.honestNote}
          </p>

          <div className="mt-8 flex flex-wrap gap-3">
            <Link href="/login/" className="ed-btn-primary px-7 text-lg">
              {s.workers.cta}
            </Link>
            <Link href="/faq/" className="ed-btn-outline-dark">
              {s.workers.faqLink}
            </Link>
          </div>
        </div>
      </section>
    </SiteShell>
  );
}

