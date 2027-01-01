"use client";

import { LivingCanvas } from "./LivingCanvas";
import { PassportCard3D } from "./PassportCard3D";
import { SectionWord } from "./SectionWord";
import { TradePhotoPlate } from "./TradePhotoPlate";
import { useSiteMessages } from "./useSiteMessages";

/**
 * Balanced 4-chapter process walkthrough for /how-it-works/.
 * Alternating rows, each with its own giant word behind it, eager photo
 * loading, and the real interactive Skill Passport card on step C.
 * No rules or dividers: space and the words carry the rhythm.
 */
export function StoryScroll() {
  const { s } = useSiteMessages();

  const chapters = [
    {
      id: "photo",
      word: s.bgWords.howItWorks.photo,
      photo: "hero-hands-wiring",
      alt: s.photos.heroWiring,
      ...s.howItWorks.steps.photo,
    },
    {
      id: "mentor",
      word: s.bgWords.howItWorks.mentor,
      photo: "mentor-review-phone",
      alt: s.photos.mentorPhone,
      ...s.howItWorks.steps.mentor,
    },
    {
      id: "passport",
      word: s.bgWords.howItWorks.passport,
      photo: "trade-plumbing",
      alt: s.photos.plumbing,
      ...s.howItWorks.steps.passport,
    },
    {
      id: "verify",
      word: s.bgWords.howItWorks.verify,
      photo: "customer-verify-scan",
      alt: s.photos.verifyScan,
      ...s.howItWorks.steps.verify,
    },
  ];

  return (
    <section className="site-cotton relative isolate overflow-clip">
      <LivingCanvas tone="light" className="-z-10 opacity-70" />

      <div className="relative mx-auto w-full max-w-[78rem] px-4 pt-10 pb-6 sm:px-8 lg:pt-14 lg:pb-10">
        {/* Clean scannable step index */}
        <nav
          aria-label={s.howItWorks.stepLabel}
          className="flex flex-wrap gap-2.5"
        >
          {chapters.map((ch) => (
            <a
              key={ch.id}
              href={`#step-${ch.id}`}
              className="group inline-flex min-h-11 items-baseline gap-2.5 rounded-full bg-[#eae4d7] px-4 py-2 text-ink no-underline transition-colors hover:bg-[#0e0e0d] hover:text-[#f4f1ea]"
            >
              <span className="ed-figures text-sm font-semibold text-[#a93e21] group-hover:text-[#e06341]">{ch.marker}</span>
              <span className="site-display text-base font-bold">{ch.title}</span>
            </a>
          ))}
        </nav>

        <div>
          {chapters.map((ch, idx) => {
            const flipped = idx % 2 === 1;
            const isPassportStep = ch.id === "passport";
            return (
              <article
                key={ch.id}
                id={`step-${ch.id}`}
                className="relative isolate grid scroll-mt-24 items-center gap-8 py-10 lg:grid-cols-12 lg:gap-16 lg:py-14"
              >
                <SectionWord word={ch.word} align={flipped ? "start" : "end"} place="bottom" bleed />
                <div className={`lg:col-span-6 ${flipped ? "lg:order-2" : ""}`}>
                  {isPassportStep ? (
                    <div className="flex justify-center rounded-lg bg-[#0e0e0d] px-5 py-10 shadow-badge sm:px-8">
                      <PassportCard3D />
                    </div>
                  ) : (
                    <div className="overflow-hidden rounded-lg bg-[#0e0e0d] shadow-badge">
                      <TradePhotoPlate
                        name={ch.photo}
                        alt={ch.alt}
                        width={960}
                        height={720}
                        priority
                        className="aspect-[4/3] w-full"
                      />
                    </div>
                  )}
                </div>

                <div className={`lg:col-span-6 ${flipped ? "lg:order-1" : ""}`}>
                  <p className="ed-figures text-sm font-semibold text-[#c84b2a]">
                    {s.howItWorks.stepLabel} {ch.marker}
                  </p>
                  <h2 className="site-display site-h2 mt-3 text-ink">{ch.title}</h2>
                  <p className="site-lead mt-4 max-w-[44ch] text-muted">{ch.body}</p>
                  <p className="mt-5 max-w-[44ch] w-fit rounded-md bg-[#c59a3d]/15 px-4 py-3 text-base font-semibold text-ink">
                    {ch.detail}
                  </p>
                </div>
              </article>
            );
          })}
        </div>
      </div>
    </section>
  );
}
