"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { nameMatches, type Problem } from "@/lib/onboarding";
import { Alerts, Input } from "./fields";

type Props = {
  name: string;
  /** What tells this worker from a namesake. */
  workerId: number;
  district: string;
  supervisor: string;
  sending: boolean;
  problems: Problem[];
  onConfirm: () => void;
  onClose: () => void;
};

/** Withdrawal erases a person's data, so their name has to be typed out. */
export function WithdrawDialog({ name, workerId, district, supervisor, sending, problems, onConfirm, onClose }: Props) {
  const t = useTranslations("admin");
  const dialog = useRef<HTMLDialogElement>(null);
  const [typed, setTyped] = useState("");
  const matches = nameMatches(typed, name);

  useEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
  }, []);

  function submit(event: FormEvent) {
    event.preventDefault();
    if (matches && !sending) onConfirm();
  }

  return (
    <dialog
      ref={dialog}
      className="confirm"
      aria-labelledby="withdraw-title"
      // Escape must not hide a withdrawal that is under way.
      onCancel={(e) => sending && e.preventDefault()}
      onClose={onClose}
    >
      <h2 id="withdraw-title">{t("withdrawTitle", { name })}</h2>
      <p>{t("workerId", { id: String(workerId) })}</p>
      <p>{district}</p>
      <p>{t("currentSupervisor", { name: supervisor })}</p>
      <p>
        <strong>
          <span aria-hidden="true">⚠️</span> {t("withdrawWarning")}
        </strong>
      </p>
      <form method="post" onSubmit={submit}>
        <Input label={t("typeName", { name })} value={typed} onChange={(e) => setTyped(e.target.value)} />
        <Alerts problems={problems} />
        <button type="submit" className="danger" disabled={!matches || sending}>
          <span aria-hidden="true">🗑️</span> {t(sending ? "saving" : "confirmWithdraw")}
        </button>
      </form>
      <button type="button" onClick={onClose} disabled={sending}>
        <span aria-hidden="true">✖️</span> {t("cancel")}
      </button>
    </dialog>
  );
}
