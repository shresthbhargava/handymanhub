"use client";

import { LivingCanvas } from "./LivingCanvas";
import { PassportCard3D } from "./PassportCard3D";
import { TradePhotoPlate } from "./TradePhotoPlate";
import { useSiteMessages } from "./useSiteMessages";

/**
 * Balanced 4-chapter process walkthrough for /how-it-works/.
 * Replaces the sticky vertical bar with crisp alternating rows, eager photo
 * loading, and the real interactive Skill Passport card on Step 03.
 */
export function StoryScroll() {
  const { s } = useSiteMessages();

  const chapters = [
    {
      id: "photo",
      photo: "hero-hands-wiring",
      alt: s.photos.heroWiring,
      ...s.howItWorks.steps.photo,
    },
    {
      id: "mentor",
      photo: "mentor-review-phone",
      alt: s.photos.mentorPhone,
      ...s.howItWorks.steps.mentor,
    },
    {
      id: "passport",
      photo: "trade-plumbing",
      alt: s.photos.plumbing,
      ...s.howItWorks.steps.passport,
    },
    {
      id: "verify",
      photo: "customer-verify-scan",
      alt: s.photos.verifyScan,
      ...s.howItWorks.steps.verify,
    },
  ];

  return (
    <section className="site-draft-grid relative isolate overflow-x-clip border-y border-line">
      <div aria-hidden="true" className="ed-arches-light pointer-events-none absolute inset-0 -z-10" />
      <LivingCanvas tone="light" className="-z-10 opacity-45" />

      <div className="relative z-10 mx-auto w-full max-w-[78rem] px-4 py-14 sm:px-8 lg:py-20">
        {/* Clean scannable step index */}
        <nav
          aria-label={s.howItWorks.stepLabel}
          className="grid gap-3 border-b border-line pb-10 sm:grid-cols-2 lg:grid-cols-4 lg:gap-6"
        >
          {chapters.map((ch) => (
            <a
              key={ch.id}
              href={`#step-${ch.id}`}
              className="flex items-baseline gap-3 py-2 text-ink no-underline transition-colors hover:text-[#c84b2a]"
            >
              <span className="ed-figures text-sm font-semibold text-[#c84b2a]">{ch.marker}</span>
              <span className="site-display text-base font-bold">{ch.title}</span>
            </a>
          ))}
        </nav>

        <div className="divide-y divide-line">
          {chapters.map((ch, idx) => {
            const flipped = idx % 2 === 1;
            const isPassportStep = ch.id === "passport";
            return (
              <article
                key={ch.id}
                id={`step-${ch.id}`}
                className="grid scroll-mt-24 items-center gap-10 py-14 lg:grid-cols-12 lg:gap-16 lg:py-16"
              >
                <div className={`lg:col-span-6 ${flipped ? "lg:order-2" : ""}`}>
                  {isPassportStep ? (
                    <div className="flex justify-center rounded-lg bg-[#0e0e0d] px-5 py-10 shadow-badge sm:px-8">
                      <PassportCard3D />
                    </div>
                  ) : (
                    <div className="overflow-hidden rounded-lg border border-line bg-[#0e0e0d] shadow-badge">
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
                  <p className="mt-5 max-w-[44ch] border-s-2 border-[#c59a3d] ps-4 text-base font-semibold text-ink">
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
