"use client";

import { useTranslations } from "next-intl";
import Link from "next/link";
import { useRef, useState, type FormEvent } from "react";
import type { TradeResponse } from "@/lib/api/types";
import { problemsFrom, type Problem } from "@/lib/onboarding";
import { normalizePhone, PHONE, PIN } from "@/lib/phone";
import { useServices } from "@/lib/services";
import { useLocale } from "@/i18n/I18nProvider";
import { Alerts, FORM, Input, only } from "./fields";
import { LoadFailed } from "./LoadFailed";
import { NewTrade } from "./NewTrade";
import { NEW_TRADE, TradeSelect } from "./SupervisorPicker";
import { useOnline } from "./useOnline";
import { Button, compactButtonClass } from "@/components/ui/Button";
import { PlusIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";

type Props = { userId: number; role: "mentor" | "assessor"; onSending: (sending: boolean) => void };

/** A mentor's or an assessor's account. A mentor also has a trade and experience. */
export function StaffForm({ userId, role, onSending }: Props) {
  const t = useTranslations("admin");
  const { api } = useServices();
  const { locale } = useLocale();
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [tradeId, setTradeId] = useState("");
  const [problems, setProblems] = useState<Problem[]>([]);
  const [created, setCreated] = useState<string | null>(null);
  // A trade made in this form, and what the form last said about a trade.
  const [madeHere, setMadeHere] = useState<TradeResponse | null>(null);
  const [tradeNote, setTradeNote] = useState<{ key: "added" | "tradeExists"; trade: TradeResponse } | null>(null);
  // Tasks are still to be added to this one, made for the person just added.
  const [needsTasks, setNeedsTasks] = useState<TradeResponse | null>(null);
  const tradeName = (trade: TradeResponse) => (locale === "hi" ? trade.nameHi : trade.nameEn);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current) return;
    const form = event.currentTarget;
    const data = new FormData(form);
    const value = (key: string) => String(data.get(key) ?? "").trim();
    const account = { name: value("name"), phone: normalizePhone(value("phone")), pin: value("pin") };
    const years = value("yearsExperience");

    const found: Problem[] = [];
    if (!account.name) found.push("name");
    if (!PHONE.test(account.phone)) found.push("phone");
    if (!PIN.test(account.pin)) found.push("pin");
    // A new trade must be made first: until then there is no id.
    if (role === "mentor" && !/^\d+$/.test(tradeId)) found.push("tradeId");
    if (role === "mentor" && !/^\d{1,2}$/.test(years)) found.push("yearsExperience");
    setProblems(found);
    setCreated(null);
    setNeedsTasks(null);
    if (found.length > 0) return;

    busy.current = true;
    setSending(true);
    onSending(true);
    const body = role === "mentor" ? { ...account, tradeId: Number(tradeId), yearsExperience: Number(years) } : account;
    try {
      await api.request("POST", `/api/v1/admin/${role}s`, body, { asUser: userId, timeoutMs: 30_000 });
      form.reset();
      if (madeHere && String(madeHere.id) === tradeId) setNeedsTasks(madeHere);
      setMadeHere(null);
      setTradeNote(null);
      setTradeId("");
      setCreated(account.name);
    } catch (e) {
      // The error only: the request holds a PIN.
      console.warn(`Could not create the ${role}`, e);
      setProblems(problemsFrom(e));
    }
    busy.current = false;
    setSending(false);
    onSending(false);
  }

  if (role === "mentor" && trades.data === null) return <LoadFailed retry={trades.reload} />;

  return (
    // post: a form sent without the script must never put a PIN in the URL.
    <form method="post" noValidate onSubmit={submit} className={FORM}>
      <Input label={t("name")} name="name" maxLength={100} problems={only(problems, "name", "nameCharacters")} />
      <Input
        label={t("phone")}
        name="phone"
        type="tel"
        inputMode="numeric"
        maxLength={16}
        problems={only(problems, "phone", "phoneTaken")}
      />
      <Input label={t("pin")} name="pin" inputMode="numeric" maxLength={6} problems={only(problems, "pin")} />
      {role === "mentor" && (
        <>
          <TradeSelect
            trades={trades.data ?? []}
            value={tradeId}
            onChange={(next) => {
              setTradeId(next);
              setTradeNote(null);
            }}
            problems={only(problems, "tradeId")}
            allowNew
          />
          {tradeId === NEW_TRADE && (
            <NewTrade
              userId={userId}
              onSending={(busy) => {
                setSending(busy);
                onSending(busy);
              }}
              onAdded={(trade) => {
                trades.setData((now) => [...now, trade]);
                setTradeId(String(trade.id));
                setMadeHere(trade);
                setTradeNote({ key: "added", trade });
                setProblems((now) => now.filter((p) => p !== "tradeId"));
              }}
              onExisting={(trade) => {
                // It may have been added since the list was loaded.
                trades.setData((now) => (now.some((each) => each.id === trade.id) ? now : [...now, trade]));
                setTradeId(String(trade.id));
                setTradeNote({ key: "tradeExists", trade });
                setProblems((now) => now.filter((p) => p !== "tradeId"));
              }}
            />
          )}
          {tradeNote && (
            <Notice tone={tradeNote.key === "added" ? "ok" : "info"} role="status">
              {t(tradeNote.key, { name: tradeName(tradeNote.trade) })}
            </Notice>
          )}
          <Input
            label={t("years")}
            name="yearsExperience"
            inputMode="numeric"
            maxLength={2}
            problems={only(problems, "yearsExperience")}
          />
        </>
      )}
      <Alerts
        problems={problems.filter(
          (p) => !["name", "nameCharacters", "phone", "phoneTaken", "pin", "tradeId", "yearsExperience"].includes(p),
        )}
      />
      {created && (
        <Notice tone="ok" role="status">
          {t("created", { name: created })}
        </Notice>
      )}
      {needsTasks && (
        <>
          <Notice tone="info" role="status">
            {t("newTradeAdded")}
          </Notice>
          <Link
            href={`/admin/catalogue/?trade=${encodeURIComponent(needsTasks.code)}`}
            className={`${compactButtonClass("secondary")} justify-self-start`}
          >
            {t("addTasksFor", { name: tradeName(needsTasks) })}
          </Link>
        </>
      )}
      <Button variant="primary" type="submit" disabled={sending} className="min-h-14 text-lg">
        <PlusIcon className="size-5 shrink-0" />
        {sending ? t("saving") : t(role === "mentor" ? "createMentor" : "createAssessor")}
      </Button>
    </form>
  );
}
