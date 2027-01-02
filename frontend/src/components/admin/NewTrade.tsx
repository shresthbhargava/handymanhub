"use client";

import { useTranslations } from "next-intl";
import { useRef, useState, type KeyboardEvent } from "react";
import type { TradeResponse } from "@/lib/api/types";
import { catalogueProblemsFrom, codeFromName, existingTrade, tidyName, tradeProblems } from "@/lib/catalogue";
import type { Problem } from "@/lib/onboarding";
import { useServices } from "@/lib/services";
import { Alerts, Input, only, PLAIN_FIELDSET } from "./fields";
import { Button } from "@/components/ui/Button";
import { PlusIcon } from "@/components/ui/icons";

type Props = {
  userId: number;
  /** Made here: it has no tasks yet. */
  onAdded: (trade: TradeResponse) => void;
  /** The server already had it, under this or another spelling. */
  onExisting: (trade: TradeResponse) => void;
  onSending: (sending: boolean) => void;
};

const SHOWN_AT_FIELD: Problem[] = ["code", "codeTaken", "nameEn", "nameHi"];

/**
 * A trade added from inside another form, so it is not a form of its own: its
 * button makes the trade, and Enter in its fields does the same.
 */
export function NewTrade({ userId, onAdded, onExisting, onSending }: Props) {
  const t = useTranslations("admin");
  const { api } = useServices();
  const [fields, setFields] = useState({ code: "", nameEn: "", nameHi: "" });
  // The code follows the English name until it is typed over.
  const [codeEdited, setCodeEdited] = useState(false);
  const [problems, setProblems] = useState<Problem[]>([]);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  async function create() {
    if (busy.current) return;
    const found = tradeProblems(fields);
    setProblems(found);
    if (found.length > 0) return;
    busy.current = true;
    setSending(true);
    onSending(true);
    const body = { code: fields.code, nameEn: tidyName(fields.nameEn), nameHi: tidyName(fields.nameHi) };
    try {
      onAdded(await api.request<TradeResponse>("POST", "/api/v1/admin/trades", body, { asUser: userId }));
    } catch (e) {
      console.warn("Could not add the trade", e);
      const existing = existingTrade(e);
      if (existing) onExisting(existing);
      else setProblems(catalogueProblemsFrom(e));
    }
    busy.current = false;
    setSending(false);
    onSending(false);
  }

  function enter(event: KeyboardEvent) {
    if (event.key !== "Enter") return;
    // Not the outer form: the person can't be added before their trade is.
    event.preventDefault();
    void create();
  }

  return (
    <fieldset
      className={`${PLAIN_FIELDSET} grid gap-5 border-s-4 border-line ps-4`}
      disabled={sending}
      onKeyDown={enter}
    >
      <legend className="sr-only">{t("newTrade")}</legend>
      <Input
        label={t("nameHi")}
        lang="hi"
        value={fields.nameHi}
        maxLength={100}
        onChange={(e) => setFields((now) => ({ ...now, nameHi: e.target.value }))}
        problems={only(problems, "nameHi")}
      />
      <Input
        label={t("nameEn")}
        lang="en"
        value={fields.nameEn}
        maxLength={100}
        onChange={(e) => {
          const nameEn = e.target.value;
          setFields((now) => ({ ...now, nameEn, ...(!codeEdited && { code: codeFromName(nameEn) }) }));
        }}
        problems={only(problems, "nameEn")}
      />
      <Input
        label={t("tradeCode")}
        hint={t("codeHint")}
        value={fields.code}
        maxLength={40}
        autoCapitalize="characters"
        onChange={(e) => {
          setCodeEdited(true);
          setFields((now) => ({ ...now, code: e.target.value.toUpperCase() }));
        }}
        problems={only(problems, "code", "codeTaken")}
      />
      <Alerts problems={problems.filter((p) => !SHOWN_AT_FIELD.includes(p))} />
      <Button variant="secondary" onClick={() => void create()} className="justify-self-start">
        <PlusIcon className="size-5 shrink-0" />
        {t(sending ? "saving" : "createTrade")}
      </Button>
    </fieldset>
  );
}
