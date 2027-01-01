"use client";

import { useReducedMotion } from "motion/react";
import { useId, useState } from "react";
import { Button } from "@/components/ui/Button";
import { CheckCircleIcon, KeyIcon, RetryIcon, SealIcon, XCircleIcon } from "@/components/ui/icons";
import { verifyPassport } from "@/lib/passport/verify";
import {
  buildExampleToken,
  EXAMPLE_DEFAULT_COUNTS,
  EXAMPLE_NOW_MS,
  EXAMPLE_PASSPORT_KEY,
} from "./examplePassport";
import { useSiteMessages } from "./useSiteMessages";

type CheckPhase = "idle" | "checking" | "genuine" | "not_genuine";

/**
 * Interactive offline cryptographic verification demo.
 * Runs the real Ed25519 `verifyPassport()` inside the browser with zero network
 * requests. Editing either count re-encodes only the payload bytes so the
 * signature check genuinely fails and resolves to "Not genuine".
 */
export function VerifyPassportDemo({ id }: { id?: string }) {
  const { s } = useSiteMessages();
  const reducedMotion = useReducedMotion();
  const trade1Id = useId();
  const trade2Id = useId();
  const headingId = useId();

  const [wiringCount, setWiringCount] = useState<number>(EXAMPLE_DEFAULT_COUNTS.houseWiring);
  const [plumbingCount, setPlumbingCount] = useState<number>(EXAMPLE_DEFAULT_COUNTS.plumbing);
  const [phase, setPhase] = useState<CheckPhase>("idle");
  const [step, setStep] = useState<number>(0);

  const isEdited =
    wiringCount !== EXAMPLE_DEFAULT_COUNTS.houseWiring ||
    plumbingCount !== EXAMPLE_DEFAULT_COUNTS.plumbing;

  async function wait(ms: number) {
    if (reducedMotion) return;
    await new Promise((resolve) => setTimeout(resolve, ms));
  }

  async function handleCheck() {
    setPhase("checking");
    setStep(1);
    await wait(240);
    setStep(2);

    const token = buildExampleToken(wiringCount, plumbingCount);
    const result = await verifyPassport(token, [EXAMPLE_PASSPORT_KEY], EXAMPLE_NOW_MS);

    await wait(320);
    setStep(3);
    await wait(180);

    if (result.verdict === "genuine") {
      setPhase("genuine");
    } else {
      setPhase("not_genuine");
    }
  }

  function handleReset() {
    setWiringCount(EXAMPLE_DEFAULT_COUNTS.houseWiring);
    setPlumbingCount(EXAMPLE_DEFAULT_COUNTS.plumbing);
    setPhase("idle");
    setStep(0);
  }

  function parseCount(value: string, fallback: number): number {
    const parsed = Number.parseInt(value, 10);
    if (Number.isNaN(parsed)) return fallback;
    return Math.max(0, Math.min(999, parsed));
  }

  const steps = [s.verifyDemo.step1, s.verifyDemo.step2, s.verifyDemo.step3];

  return (
    <section
      id={id}
      aria-labelledby={headingId}
      className="site-dark site-draft-grid-dark relative border-y border-line"
    >
      <div className="mx-auto grid w-full max-w-[75rem] gap-10 px-4 py-16 sm:px-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.05fr)] lg:items-start lg:gap-16 lg:py-24">
        {/* Left: Controls */}
        <div>
          <p className="inline-flex items-center gap-2 rounded-full border border-helmet/50 bg-helmet/10 px-3.5 py-1 text-sm font-semibold text-helmet">
            <KeyIcon className="size-4 shrink-0" />
            <span>{s.verifyDemo.badge}</span>
          </p>

          <h2 id={headingId} className="site-display site-h2 mt-5 text-on-foot">
            {s.verifyDemo.title}
          </h2>
          <p className="site-lead mt-4 max-w-[46ch] text-muted">{s.verifyDemo.lead}</p>

          <div className="mt-8 grid gap-4 sm:grid-cols-2">
            <div className="grid gap-1.5">
              <label htmlFor={trade1Id} className="text-sm font-semibold text-on-foot">
                {s.verifyDemo.trade1Label}
              </label>
              <input
                id={trade1Id}
                type="number"
                min={0}
                max={999}
                inputMode="numeric"
                value={wiringCount}
                onChange={(e) => {
                  setWiringCount(parseCount(e.target.value, 0));
                  setPhase("idle");
                  setStep(0);
                }}
                className="site-demo-input block min-h-12 w-full rounded-md px-3.5 py-2 font-display text-lg font-bold tabular-nums focus-visible:outline-[#f2b705]"
              />
            </div>

            <div className="grid gap-1.5">
              <label htmlFor={trade2Id} className="text-sm font-semibold text-on-foot">
                {s.verifyDemo.trade2Label}
              </label>
              <input
                id={trade2Id}
                type="number"
                min={0}
                max={999}
                inputMode="numeric"
                value={plumbingCount}
                onChange={(e) => {
                  setPlumbingCount(parseCount(e.target.value, 0));
                  setPhase("idle");
                  setStep(0);
                }}
                className="site-demo-input block min-h-12 w-full rounded-md px-3.5 py-2 font-display text-lg font-bold tabular-nums focus-visible:outline-[#f2b705]"
              />
            </div>
          </div>

          <p className={`mt-3 text-sm ${isEdited ? "font-semibold text-helmet" : "text-muted"}`}>
            {isEdited ? s.verifyDemo.tamperedNote : s.verifyDemo.editHint}
          </p>

          <div className="mt-6 flex flex-wrap gap-3">
            <Button
              variant="primary"
              onClick={handleCheck}
              disabled={phase === "checking"}
              className="text-base sm:text-lg"
            >
              {phase === "checking" ? s.verifyDemo.checkingBtn : s.verifyDemo.checkBtn}
            </Button>
            {(isEdited || phase !== "idle") && (
              <button
                type="button"
                onClick={handleReset}
                className="inline-flex min-h-12 items-center gap-2 rounded-md border-2 border-limewash/40 px-4 text-base font-semibold text-on-foot hover:border-helmet hover:text-helmet"
              >
                <RetryIcon className="size-5 shrink-0" />
                <span>{s.verifyDemo.resetBtn}</span>
              </button>
            )}
          </div>
        </div>

        {/* Right: Stamped Live Cryptographic Result */}
        <div
          className={
            "site-paper overflow-hidden rounded-lg border-2 shadow-badge transition-colors " +
            (phase === "not_genuine"
              ? "border-danger"
              : phase === "genuine"
                ? "border-verified"
                : "border-line")
          }
        >
          {/* Yellow band appears ONLY when untouched & genuinely verified (matches VerifyView rule) */}
          <div
            className={
              "px-5 pt-3.5 " +
              (phase === "genuine" ? "bg-helmet text-site-slate" : "bg-site-slate/8 text-site-slate")
            }
          >
            <div className="flex items-center justify-between gap-2 pb-3">
              <span className="site-display text-lg font-extrabold">{s.passportCard.issuerValue}</span>
              <span className="rounded-full border border-site-slate/40 px-2.5 py-0.5 text-sm font-semibold">
                {s.nav.verify}
              </span>
            </div>
            <div aria-hidden="true" className="ruler -mx-5 h-3" />
          </div>

          <div className="px-5 py-6 sm:px-6">
            {/* Step progress list */}
            <ol className="divide-y divide-line border-y border-line">
              {steps.map((label, idx) => {
                const n = idx + 1;
                const active = phase === "checking" && step === n;
                const failedFinal = phase === "not_genuine" && n === 3;
                const done = (phase === "genuine" && n <= 3) || step > n || (phase === "not_genuine" && n < 3);
                return (
                  <li key={label} className="flex items-center justify-between gap-3 py-3 text-sm sm:text-base">
                    <span className={active ? "font-semibold text-site-slate" : "text-muted"}>{label}</span>
                    <span className="shrink-0 font-semibold">
                      {failedFinal ? (
                        <XCircleIcon className="size-5 text-danger" />
                      ) : done ? (
                        <CheckCircleIcon className="size-5 text-verified" />
                      ) : active ? (
                        <span className="inline-block size-3 rounded-full bg-helmet" />
                      ) : (
                        <span className="inline-block size-3 rounded-full border-2 border-line" />
                      )}
                    </span>
                  </li>
                );
              })}
            </ol>

            {/* Verdict panel */}
            <div aria-live="polite" className="mt-5">
              {phase === "idle" && (
                <div className="flex items-start gap-3">
                  <KeyIcon className="mt-0.5 size-6 shrink-0 text-pipe" />
                  <div>
                    <h3 className="site-display text-lg font-bold text-site-slate">{s.verifyDemo.idleTitle}</h3>
                    <p className="mt-1 text-sm text-muted">{s.verifyDemo.idleBody}</p>
                  </div>
                </div>
              )}

              {phase === "checking" && (
                <p className="text-base font-semibold text-site-slate">{s.verifyDemo.checkingBtn}</p>
              )}

              {phase === "genuine" && (
                <div className="site-stamp flex items-start gap-3 rounded-md bg-verified/10 p-4 text-verified">
                  <SealIcon className="mt-0.5 size-7 shrink-0" />
                  <div>
                    <h3 className="site-display text-xl font-extrabold">{s.verifyDemo.genuineTitle}</h3>
                    <p className="mt-1 text-sm text-site-slate">{s.verifyDemo.genuineBody}</p>
                  </div>
                </div>
              )}
            </div>

            {/* Alert sits outside polite live region so screen readers read it once immediately */}
            {phase === "not_genuine" && (
              <div
                role="alert"
                className="site-stamp mt-5 flex items-start gap-3 rounded-md bg-danger/10 p-4 text-danger"
              >
                <XCircleIcon className="mt-0.5 size-7 shrink-0" />
                <div>
                  <h3 className="site-display text-xl font-extrabold">{s.verifyDemo.notGenuineTitle}</h3>
                  <p className="mt-1 text-sm text-site-slate">{s.verifyDemo.notGenuineBody}</p>
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </section>
  );
}
