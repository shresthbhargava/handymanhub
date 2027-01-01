"use client";

import Link from "next/link";
import { SealIcon } from "@/components/ui/icons";
import { SiteShell } from "@/components/site/SiteShell";
import { StoryScroll } from "@/components/site/StoryScroll";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function HowItWorksPage() {
  const { s } = useSiteMessages();

  return (
    <SiteShell>
      <section className="site-draft-grid border-b border-line bg-page">
        <div className={`${WIDTH} pt-12 pb-12 lg:pt-20 lg:pb-16`}>
          <h1 className="site-display site-h1 max-w-[18ch] text-ink">{s.howItWorks.title}</h1>
          <p className="site-lead mt-5 max-w-[46ch] text-muted">{s.howItWorks.lead}</p>
          <p className="mt-7 inline-flex max-w-[54ch] items-start gap-2.5 rounded-md border border-line bg-surface px-4 py-3 text-sm font-semibold text-ink">
            <SealIcon className="mt-0.5 size-5 shrink-0 text-ok" />
            <span>{s.howItWorks.pilotBanner}</span>
          </p>
        </div>
      </section>

      <StoryScroll />

      {/* Explicit separation: Experimental score vs. Skill passport */}
      <section className="site-dark border-b border-line">
        <div className={`${WIDTH} py-16 lg:py-24`}>
          <h2 className="site-display site-h2 max-w-[20ch] text-on-foot">{s.howItWorks.splitTitle}</h2>
          <div className="mt-10 grid gap-8 border-t border-line pt-8 lg:grid-cols-2 lg:gap-14">
            <div className="space-y-3 border-s-2 border-[#a69f93] ps-5">
              <p className="text-sm font-semibold text-[#dfbc6d]">
                {s.howItWorks.scoreBox.label}
              </p>
              <h3 className="site-display site-h3 text-on-foot">{s.howItWorks.scoreBox.title}</h3>
              <p className="max-w-[46ch] text-muted">{s.howItWorks.scoreBox.body}</p>
            </div>

            <div className="space-y-3 border-s-2 border-[#c59a3d] ps-5">
              <p className="inline-flex items-center gap-2 text-sm font-semibold text-[#5cb590]">
                <SealIcon className="size-4 shrink-0" />
                <span>{s.howItWorks.passportBox.label}</span>
              </p>
              <h3 className="site-display site-h3 text-on-foot">{s.howItWorks.passportBox.title}</h3>
              <p className="max-w-[46ch] text-muted">{s.howItWorks.passportBox.body}</p>
            </div>
          </div>

          <div className="mt-12 flex flex-wrap gap-3">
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

