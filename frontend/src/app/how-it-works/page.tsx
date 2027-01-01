"use client";

import Link from "next/link";
import { SealIcon } from "@/components/ui/icons";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteShell } from "@/components/site/SiteShell";
import { StoryScroll } from "@/components/site/StoryScroll";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function HowItWorksPage() {
  const { s } = useSiteMessages();

  return (
    <SiteShell>
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.howItWorks.hero} align="end" place="middle" />
        <div className={`${WIDTH} pt-12 pb-6 lg:pt-20 lg:pb-8`}>
          <h1 className="site-display site-h1 max-w-[18ch] text-ink">{s.howItWorks.title}</h1>
          <p className="site-lead mt-5 max-w-[46ch] text-muted">{s.howItWorks.lead}</p>
          <p className="mt-7 inline-flex max-w-[54ch] items-start gap-2.5 rounded-md bg-surface px-4 py-3 text-sm font-semibold text-ink shadow-badge">
            <SealIcon className="mt-0.5 size-5 shrink-0 text-ok" />
            <span>{s.howItWorks.pilotBanner}</span>
          </p>
        </div>
      </section>

      <StoryScroll />

      {/* Explicit separation: Experimental score vs. Skill passport */}
      <section className="site-dark relative isolate overflow-clip">
        <SectionWord word={s.bgWords.howItWorks.split} tone="dark" align="end" place="bottom" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 max-w-[20ch] text-on-foot">{s.howItWorks.splitTitle}</h2>
          <div className="mt-10 grid gap-5 lg:grid-cols-2 lg:gap-8">
            <div className="space-y-3 rounded-lg bg-[#f4f1ea]/[0.045] p-6 lg:p-8">
              <p className="text-sm font-semibold text-[#dfbc6d]">
                {s.howItWorks.scoreBox.label}
              </p>
              <h3 className="site-display site-h3 text-on-foot">{s.howItWorks.scoreBox.title}</h3>
              <p className="max-w-[46ch] text-muted">{s.howItWorks.scoreBox.body}</p>
            </div>

            <div className="space-y-3 rounded-lg bg-[#c59a3d]/[0.11] p-6 lg:p-8">
              <p className="inline-flex items-center gap-2 text-sm font-semibold text-[#5cb590]">
                <SealIcon className="size-4 shrink-0" />
                <span>{s.howItWorks.passportBox.label}</span>
              </p>
              <h3 className="site-display site-h3 text-on-foot">{s.howItWorks.passportBox.title}</h3>
              <p className="max-w-[46ch] text-muted">{s.howItWorks.passportBox.body}</p>
            </div>
          </div>

          <div className="mt-10 flex flex-wrap gap-3">
            <Link href="/workers/" className="ed-btn-primary">
              {s.howItWorks.ctaWorkers}
            </Link>
            <Link href="/mentors/" className="ed-btn-outline-dark">
              {s.howItWorks.ctaMentors}
            </Link>
          </div>
        </div>
      </section>
    </SiteShell>
  );
}

