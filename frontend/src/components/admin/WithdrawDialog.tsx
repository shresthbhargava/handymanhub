"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { nameMatches, type Problem } from "@/lib/onboarding";
import { Alerts, Input } from "./fields";
import { Button } from "@/components/ui/Button";
import { Notice } from "@/components/ui/Notice";
import { CloseIcon, TrashIcon } from "@/components/ui/icons";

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
      // A name with two spaces must look like one that has to be typed with two.
      className={
        "ds m-auto w-[min(32rem,calc(100%-2rem))] rounded-lg border-2 border-danger bg-page p-5 text-ink " +
        "backdrop:bg-site-slate/70 [&_label]:whitespace-pre-wrap [&_label]:wrap-anywhere"
      }
      aria-labelledby="withdraw-title"
      // Escape must not hide a withdrawal that is under way.
      onCancel={(e) => sending && e.preventDefault()}
      onClose={onClose}
    >
      <h2 id="withdraw-title" className="text-xl font-bold whitespace-pre-wrap wrap-anywhere">
        {t("withdrawTitle", { name })}
      </h2>
      <div className="mt-3 grid gap-0.5 text-muted">
        <p>{t("workerId", { id: String(workerId) })}</p>
        <p>{district}</p>
        <p>{t("currentSupervisor", { name: supervisor })}</p>
      </div>
      <Notice tone="danger" className="mt-4">
        {t("withdrawWarning")}
      </Notice>
      <form method="post" onSubmit={submit} className="mt-5 grid gap-4">
        <Input label={t("typeName", { name })} value={typed} onChange={(e) => setTyped(e.target.value)} />
        <Alerts problems={problems} />
        <Button variant="danger" type="submit" disabled={!matches || sending} className="w-full">
          <TrashIcon className="size-5 shrink-0" />
          {t(sending ? "saving" : "confirmWithdraw")}
        </Button>
      </form>
      <Button variant="secondary" onClick={onClose} disabled={sending} className="mt-3 w-full">
        <CloseIcon className="size-5 shrink-0" />
        {t("cancel")}
      </Button>
    </dialog>
  );
}
