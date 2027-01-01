"use client";

import Link from "next/link";
import { LockIcon, SealIcon, TallyIcon } from "@/components/ui/icons";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteShell } from "@/components/site/SiteShell";
import { TradePhotoPlate } from "@/components/site/TradePhotoPlate";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function AboutPage() {
  const { s } = useSiteMessages();

  const roadmap = [
    s.about.rows.live,
    s.about.rows.score,
    s.about.rows.passports,
    s.about.rows.booking,
  ];

  const pillars = [
    { Icon: SealIcon, ...s.about.pillars.sig },
    { Icon: TallyIcon, ...s.about.pillars.min },
    { Icon: LockIcon, ...s.about.pillars.consent },
  ];

  return (
    <SiteShell>
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.about.hero} align="end" place="middle" />
        <div className={`${WIDTH} pt-14 pb-12 lg:pt-20 lg:pb-16`}>
          <h1 className="site-display site-h1 max-w-[18ch] text-ink">{s.about.title}</h1>
          <p className="site-lead mt-5 max-w-[52ch] text-muted">{s.about.lead}</p>
        </div>
      </section>

      {/* Wide documentary craft strip: a picture, not a section of its own */}
      <div className="bg-foot">
        <TradePhotoPlate
          name="customer-verify-scan"
          alt={s.photos.verifyScan}
          width={1280}
          height={720}
          sizes="100vw"
          className="aspect-[21/9] w-full max-h-[28rem]"
        />
      </div>

      {/* Roadmap ledger */}
      <section className="ed-linen relative isolate overflow-clip">
        <SectionWord word={s.bgWords.about.roadmap} align="end" place="top" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 max-w-[20ch] text-ink">{s.about.roadmapTitle}</h2>
          <dl className="mt-8 space-y-3">
            {roadmap.map((row) => (
              <div
                key={row.title}
                className="grid gap-2 rounded-lg bg-surface/70 px-5 py-5 md:grid-cols-[14rem_minmax(0,1fr)] md:gap-8 md:px-7"
              >
                <dt className="text-sm font-semibold text-muted">{row.status}</dt>
                <dd>
                  <h3 className="site-display site-h3 text-ink">{row.title}</h3>
                  <p className="mt-2 max-w-[56ch] text-muted">{row.body}</p>
                </dd>
              </div>
            ))}
          </dl>
        </div>
      </section>

      {/* Dark slate privacy & crypto pillars */}
      <section className="site-dark relative isolate overflow-clip">
        <SectionWord word={s.bgWords.about.tech} tone="dark" align="start" place="bottom" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 text-on-foot">{s.about.techTitle}</h2>
          <div className="mt-10 grid gap-8 md:grid-cols-3 md:gap-10">
            {pillars.map(({ Icon, term, body }) => (
              <div key={term}>
                <Icon className="size-7 text-helmet" />
                <h3 className="site-display site-h3 mt-4 text-on-foot">{term}</h3>
                <p className="mt-2.5 text-muted">{body}</p>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Radical honesty closing band */}
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.about.honesty} align="end" place="bottom" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <div className="max-w-[46rem]">
            <h2 className="site-display site-h2 text-ink">{s.about.honestyTitle}</h2>
            <p className="site-lead mt-4 text-muted">{s.about.honestyBody}</p>
            <p className="mt-6 w-fit rounded-md bg-[#c59a3d]/15 px-4 py-3 text-sm font-semibold text-ink">
              {s.footer.experimental}
            </p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link href="/how-it-works/" className="ed-btn-obsidian">
                {s.nav.howItWorks}
              </Link>
              <Link href="/faq/" className="ed-btn-outline-light">
                {s.nav.faq}
              </Link>
            </div>
          </div>
        </div>
      </section>
    </SiteShell>
  );
}

