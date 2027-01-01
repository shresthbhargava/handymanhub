"use client";

import { useTranslations } from "next-intl";
import { Choice } from "@/components/ui/Field";
import type { ConsentText } from "@/lib/api/types";

export type Method = "SELF" | "WITNESSED";

const METHODS = [
  { value: "SELF", label: "self" },
  { value: "WITNESSED", label: "witnessed" },
] as const;

/** The whole text. Its headings are marked "#" or "**"; every other line is shown as written. */
export function Wording({ consent, className }: { consent: ConsentText; className?: string }) {
  return (
    // A document to read: a surface of its own, and a measure short enough to follow.
    <div
      lang={consent.language}
      className={`grid max-w-prose gap-3 rounded-lg border border-line bg-surface p-5 wrap-anywhere ${className ?? ""}`.trim()}
    >
      {consent.text
        .split("\n")
        .filter((line) => line.trim())
        .map((line, i) => {
          if (line.startsWith("# "))
            return (
              <h3 key={i} className="mt-2 text-lg first:mt-0">
                {line.slice(2)}
              </h3>
            );
          const bold = /^\*\*(.+)\*\*$/.exec(line.trim());
          return <p key={i}>{bold ? <strong className="font-semibold">{bold[1]}</strong> : line}</p>;
        })}
    </div>
  );
}

type Props = {
  consent: ConsentText;
  method: Method | null;
  onMethod: (method: Method) => void;
  agreed: boolean;
  onAgreed: (agreed: boolean) => void;
};

export function ConsentBlock({ consent, method, onMethod, agreed, onAgreed }: Props) {
  const t = useTranslations("admin");
  return (
    <>
      <p className="text-sm text-muted">{t("consentVersion", { version: consent.version })}</p>
      <Wording consent={consent} />
      <fieldset className="m-0 min-w-0 border-0 p-0">
        <legend className="mb-1 p-0 font-semibold">{t("method")}</legend>
        {METHODS.map(({ value, label }) => (
          <Choice key={value} type="radio" name="method" checked={method === value} onChange={() => onMethod(value)}>
            {t(label)}
          </Choice>
        ))}
      </fieldset>
      <Choice
        type="checkbox"
        required
        checked={agreed}
        onChange={(e) => onAgreed(e.target.checked)}
        className="rounded-md border-2 border-field px-3"
      >
        {t("agreed")}
      </Choice>
    </>
  );
}
