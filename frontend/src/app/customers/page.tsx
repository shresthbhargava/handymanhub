"use client";

import Link from "next/link";
import { HouseIcon } from "@/components/ui/icons";
import { SectionWord } from "@/components/site/SectionWord";
import { SiteShell } from "@/components/site/SiteShell";
import { TradePhotoPlate } from "@/components/site/TradePhotoPlate";
import { useSiteMessages } from "@/components/site/useSiteMessages";

const WIDTH = "mx-auto w-full max-w-[75rem] px-4 sm:px-8";

export default function CustomersPage() {
  const { s } = useSiteMessages();

  const rows = [
    s.customers.rows.r1,
    s.customers.rows.r2,
    s.customers.rows.r3,
    s.customers.rows.r4,
  ];

  return (
    <SiteShell>
      {/* Editorial hero */}
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.customers.hero} align="start" place="bottom" />
        <div className={`${WIDTH} grid items-center gap-10 py-12 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)] lg:gap-16 lg:py-16`}>
          <div>
            <h1 className="site-display site-h1 max-w-[16ch] text-ink">{s.customers.title}</h1>
            <p className="site-lead mt-5 max-w-[44ch] text-muted">{s.customers.lead}</p>
            <p className="mt-6 flex max-w-[48ch] items-start gap-2.5 rounded-md bg-surface px-4 py-3 text-sm font-semibold text-ink shadow-badge">
              <HouseIcon className="mt-0.5 size-5 shrink-0 text-ink" />
              <span>{s.customers.pilotStatus}</span>
            </p>
            <div className="mt-7 flex flex-wrap gap-3">
              <Link href="/verify/" className="ed-btn-primary">
                {s.customers.verifyLink}
              </Link>
              <Link href="/how-it-works/" className="ed-btn-outline-light">
                {s.customers.howLink}
              </Link>
            </div>
          </div>

          <TradePhotoPlate
            name="customer-verify-scan"
            alt={s.photos.verifyScan}
            width={1280}
            height={720}
            priority
            sizes="(max-width: 1023px) 100vw, 48vw"
            className="aspect-[16/10] w-full rounded-lg shadow-badge"
          />
        </div>
      </section>

      {/* What a passport tells you / does not tell you */}
      <section className="ed-linen relative isolate overflow-clip">
        <SectionWord word={s.bgWords.customers.table} align="end" place="top" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 max-w-[20ch] text-ink">{s.customers.tableTitle}</h2>

          <div className="-mx-3 mt-8 overflow-x-auto">
            <table className="w-full min-w-[32rem] border-separate border-spacing-x-3 border-spacing-y-2 text-start">
              <thead>
                <tr className="text-base font-bold">
                  <th scope="col" className="w-1/2 rounded-md bg-[#2e6f56] px-5 py-3 text-start text-[#f4f1ea]">
                    {s.customers.doesCol}
                  </th>
                  <th scope="col" className="w-1/2 rounded-md bg-[#0e0e0d] px-5 py-3 text-start text-[#f4f1ea]">
                    {s.customers.doesNotCol}
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <tr key={row.does}>
                    <td className="rounded-md bg-surface px-5 py-4 align-top text-ink">{row.does}</td>
                    <td className="rounded-md bg-surface/60 px-5 py-4 align-top text-muted">{row.doesNot}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </section>

      {/* Quiet future employers note */}
      <section className="site-cotton relative isolate overflow-clip">
        <SectionWord word={s.bgWords.customers.employers} align="end" place="bottom" />
        <div className={`${WIDTH} py-14 lg:py-20`}>
          <h2 className="site-display site-h2 max-w-[22ch] text-ink">{s.customers.employersTitle}</h2>
          <p className="site-lead mt-4 max-w-[54ch] text-muted">{s.customers.employersBody}</p>
        </div>
      </section>
    </SiteShell>
  );
}

