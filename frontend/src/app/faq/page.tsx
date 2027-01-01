"use client";

import Link from "next/link";
import { buttonClass } from "@/components/ui/Button";
import { PlusIcon } from "@/components/ui/icons";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteShell } from "@/components/site/SiteShell";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function FaqPage() {
  const { s } = useSiteMessages();

  const groups = [
    {
      id: "passport",
      word: s.bgWords.faq.passport,
      title: s.faq.groups.passport.title,
      items: [
        s.faq.groups.passport.q1,
        s.faq.groups.passport.q2,
        s.faq.groups.passport.q3,
        s.faq.groups.passport.q4,
      ],
    },
    {
      id: "privacy",
      word: s.bgWords.faq.privacy,
      title: s.faq.groups.privacy.title,
      items: [
        s.faq.groups.privacy.q1,
        s.faq.groups.privacy.q2,
        s.faq.groups.privacy.q3,
      ],
    },
    {
      id: "offline",
      word: s.bgWords.faq.offline,
      title: s.faq.groups.offline.title,
      items: [
        s.faq.groups.offline.q1,
        s.faq.groups.offline.q2,
        s.faq.groups.offline.q3,
      ],
    },
    {
      id: "pilot",
      word: s.bgWords.faq.pilot,
      title: s.faq.groups.pilot.title,
      items: [
        s.faq.groups.pilot.q1,
        s.faq.groups.pilot.q2,
        s.faq.groups.pilot.q3,
      ],
    },
  ];

  return (
    <SiteShell>
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.faq.hero} align="end" place="middle" />
        <div className={`${WIDTH} pt-14 pb-12 lg:pt-20 lg:pb-16`}>
          <h1 className="site-display site-h1 max-w-[16ch] text-ink">{s.faq.title}</h1>
          <p className="site-lead mt-5 max-w-[46ch] text-muted">{s.faq.lead}</p>
        </div>
      </section>

      <section className="ed-linen">
        <div className={`${WIDTH} grid gap-10 py-12 lg:grid-cols-[16rem_minmax(0,1fr)] lg:gap-16 lg:py-20`}>
          <nav aria-label={s.faq.title} className="lg:sticky lg:top-28 lg:self-start">
            <ul className="flex flex-wrap gap-2 lg:flex-col lg:gap-1">
              {groups.map((g) => (
                <li key={g.id}>
                  <a
                    href={`#${g.id}`}
                    className="inline-flex min-h-12 items-center rounded-md px-3 font-semibold text-ink no-underline hover:bg-surface hover:text-link"
                  >
                    {g.title}
                  </a>
                </li>
              ))}
            </ul>
          </nav>

          <div className="space-y-4">
            {groups.map((g) => (
              <section
                key={g.id}
                id={g.id}
                aria-labelledby={`faq-${g.id}`}
                className="relative isolate scroll-mt-28 overflow-clip py-6"
              >
                <SectionWord word={g.word} align="end" place="bottom" />
                <h2 id={`faq-${g.id}`} className="site-display site-h2 text-ink">
                  {g.title}
                </h2>
                <div className="mt-6 space-y-2">
                  {g.items.map((item) => (
                    <details key={item.q} className="site-faq group rounded-lg bg-surface px-5">
                      <summary className="flex min-h-12 cursor-pointer items-center justify-between gap-4 py-4 text-start font-display text-lg font-bold text-ink">
                        <span>{item.q}</span>
                        <span className="site-faq-plus inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-[#eae4d7] text-ink">
                          <PlusIcon className="size-4" />
                        </span>
                      </summary>
                      <p className="max-w-[60ch] pb-5 text-base text-muted">{item.a}</p>
                    </details>
                  ))}
                </div>
              </section>
            ))}
          </div>
        </div>
      </section>

      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.faq.cta} align="center" place="bottom" />
        <div className={`${WIDTH} flex flex-col gap-6 py-16 lg:flex-row lg:items-end lg:justify-between lg:py-20`}>
          <div>
            <h2 className="site-display site-h2 text-ink">{s.faq.ctaTitle}</h2>
            <p className="site-lead mt-3 text-muted">{s.faq.ctaBody}</p>
          </div>
          <div className="flex flex-wrap gap-3">
            <Link href="/how-it-works/" className={`${buttonClass("primary")} px-6 text-base`}>
              {s.nav.howItWorks}
            </Link>
            <Link href="/login/" className={`${buttonClass("secondary")} px-6 text-base`}>
              {s.nav.login}
            </Link>
          </div>
        </div>
      </section>
    </SiteShell>
  );
}

