"use client";

import { m, useMotionValue, useSpring, useTransform } from "motion/react";
import { useTranslations } from "next-intl";
import { useMemo, useRef, useState, type PointerEvent } from "react";
import { SealIcon } from "@/components/ui/icons";
import { passportQr, qrPath } from "@/lib/passport/qr";
import { EXAMPLE_DEFAULT_COUNTS, EXAMPLE_SIGNED_TOKEN } from "./examplePassport";
import { FlipIcon, QrFrameIcon } from "./SiteIcons";
import { useSiteMessages } from "./useSiteMessages";

/**
 * Signature hero object: brushed-brass Skill Passport card.
 * Keeps all `page.test.tsx` contracts intact (figure aria-label, example badge,
 * counts only, no level/score/certificate wording).
 */
export function PassportCard3D({ className = "" }: { className?: string }) {
  const t = useTranslations("landing.card");
  const { s } = useSiteMessages();
  const [flipped, setFlipped] = useState(false);
  const stageRef = useRef<HTMLDivElement>(null);

  const qr = useMemo(() => {
    const matrix = passportQr(`https://hunarsetu.example/verify/#${EXAMPLE_SIGNED_TOKEN}`);
    return { size: matrix.modules.length, d: qrPath(matrix.modules) };
  }, []);

  const rawX = useMotionValue(0);
  const rawY = useMotionValue(0);
  const springConfig = { stiffness: 250, damping: 25, mass: 0.65 };
  const rotateY = useSpring(useTransform(rawX, [-0.5, 0.5], [-10, 10]), springConfig);
  const rotateX = useSpring(useTransform(rawY, [-0.5, 0.5], [10, -10]), springConfig);
  const sheenX = useSpring(useTransform(rawX, [-0.5, 0.5], [-42, 42]), springConfig);

  function handlePointerMove(e: PointerEvent<HTMLDivElement>) {
    if (e.pointerType !== "mouse" || flipped) return;
    const rect = stageRef.current?.getBoundingClientRect();
    if (!rect || rect.width === 0 || rect.height === 0) return;
    rawX.set((e.clientX - rect.left) / rect.width - 0.5);
    rawY.set((e.clientY - rect.top) / rect.height - 0.5);
  }

  function handlePointerLeave() {
    rawX.set(0);
    rawY.set(0);
  }

  const trades = [
    { name: t("trade1"), items: EXAMPLE_DEFAULT_COUNTS.houseWiring, mentors: EXAMPLE_DEFAULT_COUNTS.houseWiringMentors },
    { name: t("trade2"), items: EXAMPLE_DEFAULT_COUNTS.plumbing, mentors: EXAMPLE_DEFAULT_COUNTS.plumbingMentors },
  ];

  return (
    <div className={`flex flex-col items-center gap-4 ${className}`.trim()}>
      <div
        ref={stageRef}
        onPointerMove={handlePointerMove}
        onPointerLeave={handlePointerLeave}
        className="passport-stage w-full max-w-[23.5rem]"
      >
        <m.div
          style={{
            rotateX: flipped ? 0 : rotateX,
            rotateY: flipped ? 0 : rotateY,
            transformStyle: "preserve-3d",
          }}
          initial={{ opacity: 0, y: 20, rotate: -1.5 }}
          animate={{ opacity: 1, y: 0, rotate: -1.5 }}
          transition={{ duration: 0.65, ease: [0.22, 1, 0.36, 1] }}
        >
          <div className="passport-flipper" data-flipped={flipped}>
            {/* FRONT FACE */}
            <figure
              aria-label={t("caption")}
              aria-hidden={flipped}
              className="passport-face relative overflow-hidden rounded-lg border border-[#c59a3d] bg-[#f4f1ea] text-[#161513] shadow-badge"
            >
              <m.div
                aria-hidden="true"
                className="passport-sheen absolute -inset-x-1/2 inset-y-0 z-10"
                style={{ x: sheenX }}
              />

              <div className="ed-brass-band px-5 pt-3.5 pb-3.5">
                <div aria-hidden="true" className="mx-auto h-1.5 w-14 rounded-full bg-[#0e0e0d]/60" />
                <div className="mt-3.5 flex items-center justify-between gap-3">
                  <p className="site-display text-lg font-bold">{t("band")}</p>
                  <p className="text-sm font-semibold text-[#0e0e0d]/85">{t("example")}</p>
                </div>
              </div>

              <div className="px-5 pt-5 pb-4">
                <p className="ed-serif text-[2rem] leading-none text-[#161513]">{t("name")}</p>
                <table className="mt-4 w-full border-collapse text-start">
                  <thead>
                    <tr className="ed-mono text-sm text-[#5c5850]">
                      <th scope="col" className="pb-1.5 text-start font-normal">
                        {t("trade")}
                      </th>
                      <th scope="col" className="pb-1.5 text-end font-normal">
                        {t("items")}
                      </th>
                      <th scope="col" className="pb-1.5 ps-4 text-end font-normal">
                        {t("mentors")}
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {trades.map(({ name, items, mentors }) => (
                      <tr key={name} className="border-t border-[#d5cec2]">
                        <th scope="row" className="py-2.5 text-start font-semibold text-[#161513]">
                          {name}
                        </th>
                        <td className="ed-mono py-2.5 text-end text-xl font-semibold tabular-nums">{items}</td>
                        <td className="ed-mono py-2.5 ps-4 text-end text-xl font-semibold tabular-nums text-[#5c5850]">
                          {mentors}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                <p className="ed-mono mt-3.5 text-sm text-[#5c5850]">{t("validUntil")}</p>
                <p className="mt-0.5 text-sm font-semibold text-[#161513]">{t("countsOnly")}</p>
              </div>

              <div className="flex items-center gap-2.5 border-t border-dashed border-[#d5cec2] bg-[#eae4d7] px-5 py-3.5 text-[#2e6f56]">
                <SealIcon className="size-5 shrink-0" />
                <p className="text-sm font-semibold">{t("signed")}</p>
              </div>
            </figure>

            {/* BACK FACE — Example QR code */}
            <div
              aria-hidden={!flipped}
              className="passport-face passport-back flex flex-col overflow-hidden rounded-lg border border-[#c59a3d] bg-[#171614] text-[#f4f1ea] shadow-badge"
            >
              <div className="ed-brass-band px-5 pt-3.5 pb-3.5">
                <div aria-hidden="true" className="mx-auto h-1.5 w-14 rounded-full bg-[#0e0e0d]/60" />
                <div className="mt-3.5 flex items-center justify-between gap-3">
                  <p className="site-display text-lg font-bold">{s.passportCard.qrHeading}</p>
                  <QrFrameIcon className="size-5 shrink-0" />
                </div>
              </div>

              <div className="flex flex-1 flex-col items-center justify-center px-5 py-4 text-center">
                <div className="rounded-md bg-[#fbf9f4] p-2.5">
                  <svg
                    role="img"
                    aria-label={s.passportCard.qrAlt}
                    viewBox={`0 0 ${qr.size} ${qr.size}`}
                    className="size-32 sm:size-36"
                    shapeRendering="crispEdges"
                  >
                    <rect width={qr.size} height={qr.size} fill="#fbf9f4" />
                    <path d={qr.d} fill="#0e0e0d" />
                  </svg>
                </div>
                <p className="mt-3 max-w-[30ch] text-sm font-semibold leading-snug text-[#f4f1ea]">
                  {s.passportCard.qrNote}
                </p>
              </div>

              <div className="ed-mono grid grid-cols-2 gap-2 border-t border-dashed border-[#2c2a26] px-4 py-3 text-sm leading-tight">
                <div className="min-w-0">
                  <p className="text-[#a69f93]">{s.passportCard.issuerLabel}</p>
                  <p className="mt-0.5 font-semibold text-[#f4f1ea]">{s.passportCard.issuerValue}</p>
                </div>
                <div className="min-w-0 text-end">
                  <p className="text-[#a69f93]">{s.passportCard.issuedLabel}</p>
                  <p className="mt-0.5 font-semibold text-[#f4f1ea]">{s.passportCard.issuedValue}</p>
                </div>
              </div>
            </div>
          </div>
        </m.div>
      </div>

      <button
        type="button"
        aria-pressed={flipped}
        onClick={() => setFlipped((prev) => !prev)}
        className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[#38342d] bg-[#0e0e0d]/70 px-4 text-sm font-semibold text-[#f4f1ea] hover:border-[#c59a3d] hover:text-[#dfbc6d]"
      >
        <FlipIcon className="size-5 shrink-0 text-[#c59a3d]" />
        <span>{flipped ? s.passportCard.showFront : s.passportCard.showQr}</span>
      </button>
    </div>
  );
}
