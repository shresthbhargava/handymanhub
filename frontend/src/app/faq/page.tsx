"use client";

import Link from "next/link";
import { buttonClass } from "@/components/ui/Button";
import { PlusIcon } from "@/components/ui/icons";
import { SiteShell } from "@/components/site/SiteShell";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function FaqPage() {
  const { s } = useSiteMessages();

  const groups = [
    {
      id: "passport",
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
      title: s.faq.groups.privacy.title,
      items: [
        s.faq.groups.privacy.q1,
        s.faq.groups.privacy.q2,
        s.faq.groups.privacy.q3,
      ],
    },
    {
      id: "offline",
      title: s.faq.groups.offline.title,
      items: [
        s.faq.groups.offline.q1,
        s.faq.groups.offline.q2,
        s.faq.groups.offline.q3,
      ],
    },
    {
      id: "pilot",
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
      <section className="site-draft-grid border-b border-line bg-page">
        <div className={`${WIDTH} pt-14 pb-12 lg:pt-20 lg:pb-16`}>
          <h1 className="site-display site-h1 max-w-[16ch] text-ink">{s.faq.title}</h1>
          <p className="site-lead mt-5 max-w-[46ch] text-muted">{s.faq.lead}</p>
        </div>
      </section>

      <section className="border-b border-line bg-surface">
        <div className={`${WIDTH} grid gap-10 py-14 lg:grid-cols-[16rem_minmax(0,1fr)] lg:gap-16 lg:py-24`}>
          <nav aria-label={s.faq.title} className="lg:sticky lg:top-28 lg:self-start">
            <ul className="flex flex-wrap gap-2 lg:flex-col lg:gap-1">
              {groups.map((g) => (
                <li key={g.id}>
                  <a
                    href={`#${g.id}`}
                    className="inline-flex min-h-12 items-center rounded-md px-3 font-semibold text-ink no-underline hover:bg-ink/6 hover:text-link"
                  >
                    {g.title}
                  </a>
                </li>
              ))}
            </ul>
          </nav>

          <div className="space-y-14">
            {groups.map((g) => (
              <section key={g.id} id={g.id} aria-labelledby={`faq-${g.id}`} className="scroll-mt-28">
                <h2 id={`faq-${g.id}`} className="site-display site-h2 text-ink">
                  {g.title}
                </h2>
                <div className="mt-6 divide-y divide-line border-y border-line">
                  {g.items.map((item) => (
                    <details key={item.q} className="site-faq group">
                      <summary className="flex min-h-12 cursor-pointer items-center justify-between gap-4 py-5 text-start font-display text-lg font-bold text-ink">
                        <span>{item.q}</span>
                        <span className="site-faq-plus inline-flex size-8 shrink-0 items-center justify-center rounded-full border border-line text-ink">
                          <PlusIcon className="size-4" />
                        </span>
                      </summary>
                      <p className="max-w-[60ch] pb-6 text-base text-muted">{item.a}</p>
                    </details>
                  ))}
                </div>
              </section>
            ))}
          </div>
        </div>
      </section>

      <section className="site-draft-grid bg-page">
        <div className={`${WIDTH} flex flex-col gap-6 py-16 lg:flex-row lg:items-end lg:justify-between`}>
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

