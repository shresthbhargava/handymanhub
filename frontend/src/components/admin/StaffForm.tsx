"use client";

import { useTranslations } from "next-intl";
import { useRef, useState, type FormEvent } from "react";
import type { TradeResponse } from "@/lib/api/types";
import { problemsFrom, type Problem } from "@/lib/onboarding";
import { normalizePhone, PHONE, PIN } from "@/lib/phone";
import { useServices } from "@/lib/services";
import { Alerts, Input, only } from "./fields";
import { LoadFailed } from "./LoadFailed";
import { TradeSelect } from "./SupervisorPicker";
import { useOnline } from "./useOnline";

type Props = { userId: number; role: "mentor" | "assessor"; onSending: (sending: boolean) => void };

/** A mentor's or an assessor's account. A mentor also has a trade and experience. */
export function StaffForm({ userId, role, onSending }: Props) {
  const t = useTranslations("admin");
  const { api } = useServices();
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [tradeId, setTradeId] = useState("");
  const [problems, setProblems] = useState<Problem[]>([]);
  const [created, setCreated] = useState<string | null>(null);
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
    if (role === "mentor" && !tradeId) found.push("tradeId");
    if (role === "mentor" && !/^\d{1,2}$/.test(years)) found.push("yearsExperience");
    setProblems(found);
    setCreated(null);
    if (found.length > 0) return;

    busy.current = true;
    setSending(true);
    onSending(true);
    const body =
      role === "mentor" ? { ...account, tradeId: Number(tradeId), yearsExperience: Number(years) } : account;
    try {
      await api.request("POST", `/api/v1/admin/${role}s`, body, { asUser: userId, timeoutMs: 30_000 });
      form.reset();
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
    <form method="post" noValidate onSubmit={submit}>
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
            onChange={setTradeId}
            problems={only(problems, "tradeId")}
          />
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
        <p role="status">
          <span aria-hidden="true">✅</span> {t("created", { name: created })}
        </p>
      )}
      <button type="submit" className="primary" disabled={sending}>
        <span aria-hidden="true">➕</span> {sending ? t("saving") : t(role === "mentor" ? "createMentor" : "createAssessor")}
      </button>
    </form>
  );
}
