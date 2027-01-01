"use client";

import Link from "next/link";
import { BalanceIconPlaceholder } from "@/components/site/MentorFairnessIcon";
import { MentorsChecklistSample } from "@/components/site/MentorsChecklistSample";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteShell } from "@/components/site/SiteShell";
import { TradePhotoPlate } from "@/components/site/TradePhotoPlate";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function MentorsPage() {
  const { s } = useSiteMessages();

  const fairness = [
    s.mentors.fairness.secondRater,
    s.mentors.fairness.bias,
    s.mentors.fairness.ownCapture,
  ];

  return (
    <SiteShell>
      {/* Split editorial hero */}
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.mentors.hero} align="start" place="bottom" />
        <div className={`${WIDTH} grid items-center gap-10 py-12 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,0.85fr)] lg:gap-16 lg:py-16`}>
          <div>
            <h1 className="site-display site-h1 max-w-[16ch] text-ink">{s.mentors.title}</h1>
            <p className="site-lead mt-5 max-w-[44ch] text-muted">{s.mentors.lead}</p>
            <div className="mt-8 flex flex-wrap gap-3">
              <Link href="/login/#mentor" className="ed-btn-primary px-7 text-lg">
                {s.mentors.cta}
              </Link>
              <Link href="/how-it-works/" className="ed-btn-outline-light">
                {s.mentors.nextStep}
              </Link>
            </div>
          </div>

          <TradePhotoPlate
            name="mentor-review-phone"
            alt={s.photos.mentorPhone}
            width={900}
            height={1200}
            priority
            sizes="(max-width: 1023px) 100vw, 42vw"
            className="aspect-[3/4] w-full max-w-md justify-self-center rounded-lg shadow-badge lg:justify-self-end"
          />
        </div>
      </section>

      {/* Interactive sample checklist */}
      <section className="ed-linen relative isolate overflow-clip">
        <SectionWord word={s.bgWords.mentors.fairness} align="end" place="bottom" />
        <div className={`${WIDTH} grid gap-10 py-14 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)] lg:items-start lg:gap-16 lg:py-20`}>
          <MentorsChecklistSample />

          <div>
            <h2 className="site-display site-h2 text-ink">{s.mentors.fairnessTitle}</h2>
            <dl className="mt-8 space-y-6">
              {fairness.map((item) => (
                <div key={item.term}>
                  <dt className="site-display flex items-start gap-2.5 text-lg font-bold text-ink">
                    <BalanceIconPlaceholder className="mt-0.5 size-6 shrink-0 text-ink" />
                    <span>{item.term}</span>
                  </dt>
                  <dd className="ms-8 mt-1.5 max-w-[48ch] text-muted">{item.body}</dd>
                </div>
              ))}
            </dl>
          </div>
        </div>
      </section>
    </SiteShell>
  );
}

