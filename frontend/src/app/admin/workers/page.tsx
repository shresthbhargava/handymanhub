"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useRef, useState, type FormEvent } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { Alerts, Input, only } from "@/components/admin/fields";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { SupervisorPicker } from "@/components/admin/SupervisorPicker";
import { useOnline } from "@/components/admin/useOnline";
import { WithdrawDialog } from "@/components/admin/WithdrawDialog";
import type { MentorSummary, PilotWorker, TradeResponse } from "@/lib/api/types";
import { problemsFrom, type Problem } from "@/lib/onboarding";
import { PIN } from "@/lib/phone";
import { useServices } from "@/lib/services";

export default function WorkersPage() {
  return <AdminScreen title="workers">{(userId) => <Workers userId={userId} />}</AdminScreen>;
}

type Action = "supervisor" | "pin" | "withdraw";
type Open = { worker: PilotWorker; action: Action };
type Done = { key: "supervisorSaved" | "pinSaved" | "withdrawn"; name: string };

function Workers({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const { api } = useServices();
  const workers = useOnline<PilotWorker[]>(userId, "/api/v1/pilot/workers");
  const mentors = useOnline<MentorSummary[]>(userId, "/api/v1/admin/mentors");
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const [open, setOpen] = useState<Open | null>(null);
  const [problems, setProblems] = useState<Problem[]>([]);
  const [done, setDone] = useState<Done | null>(null);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);

  if (workers.data === null) return <LoadFailed retry={workers.reload} />;
  if (mentors.data === null) return <LoadFailed retry={mentors.reload} />;
  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (!workers.data || !mentors.data || !trades.data) return <p role="status">{tCommon("loading")}</p>;

  function show(next: Open | null) {
    setOpen(next);
    setProblems([]);
    setDone(null);
  }

  async function send(method: string, path: string, body: unknown, result: Done, apply: () => void) {
    if (busy.current) return;
    busy.current = true;
    setSending(true);
    setProblems([]);
    try {
      await api.request(method, path, body, { asUser: userId, timeoutMs: 30_000 });
      apply();
      setOpen(null);
      setDone(result);
    } catch (e) {
      // The error only: the request may hold a PIN.
      console.warn(`Could not ${method} ${path}`, e);
      setProblems(problemsFrom(e));
    }
    busy.current = false;
    setSending(false);
  }

  const list = workers.data;
  const supervisorOf = (worker: PilotWorker) =>
    mentors.data!.find((m) => m.mentorProfileId === worker.supervisingMentorProfileId);

  function saveSupervisor(worker: PilotWorker, mentorProfileId: number) {
    void send(
      "PUT",
      `/api/v1/admin/workers/${worker.workerProfileId}/supervisor`,
      { mentorProfileId },
      { key: "supervisorSaved", name: worker.name },
      () =>
        workers.setData(
          list.map((each) =>
            each.workerProfileId === worker.workerProfileId
              ? { ...each, supervisingMentorProfileId: mentorProfileId }
              : each,
          ),
        ),
    );
  }

  function savePin(worker: PilotWorker, pin: string) {
    if (!PIN.test(pin)) return setProblems(["pin"]);
    // On success the form, and the PIN in it, goes away.
    void send("POST", `/api/v1/admin/users/${worker.userId}/pin`, { pin }, { key: "pinSaved", name: worker.name }, () => {});
  }

  function withdraw(worker: PilotWorker) {
    void send(
      "POST",
      `/api/v1/admin/workers/${worker.workerProfileId}/consent-withdrawal`,
      undefined,
      { key: "withdrawn", name: worker.name },
      () => workers.setData(list.filter((each) => each.workerProfileId !== worker.workerProfileId)),
    );
  }

  const button = (worker: PilotWorker, action: Action, icon: string, label: "changeSupervisor" | "resetPin" | "withdraw") => (
    <button type="button" disabled={sending} onClick={() => show({ worker, action })}>
      <span aria-hidden="true">{icon}</span> {t(label)}
    </button>
  );

  return (
    <>
      {done && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t(done.key, { name: done.name })}
        </p>
      )}
      {list.length === 0 && <p>{t("noWorkers")}</p>}
      <ul className="rows">
        {list.map((worker) => {
          const supervisor = supervisorOf(worker);
          const mine = open?.worker.workerProfileId === worker.workerProfileId ? open.action : null;
          return (
            <li key={worker.workerProfileId}>
              <strong>{worker.name}</strong>
              <p>{t("workerId", { id: String(worker.workerProfileId) })}</p>
              <p>{worker.district}</p>
              <p>{t("currentSupervisor", { name: supervisor?.name ?? t("noSupervisor") })}</p>
              <div className="actions">
                <Link href={`/admin/competency/?workerId=${worker.workerListingId}`} className="button">
                  <span aria-hidden="true">📊</span> {t("competency")}
                </Link>
                {button(worker, "supervisor", "🧑‍🏫", "changeSupervisor")}
                {button(worker, "pin", "🔑", "resetPin")}
                {button(worker, "withdraw", "🗑️", "withdraw")}
              </div>
              {mine === "supervisor" && (
                <SupervisorForm
                  trades={trades.data!}
                  mentors={mentors.data!}
                  current={supervisor}
                  sending={sending}
                  problems={problems}
                  onSave={(mentorId) => saveSupervisor(worker, mentorId)}
                  onCancel={() => show(null)}
                />
              )}
              {mine === "pin" && (
                <PinForm
                  sending={sending}
                  problems={problems}
                  onSave={(pin) => savePin(worker, pin)}
                  onCancel={() => show(null)}
                />
              )}
            </li>
          );
        })}
      </ul>
      {open?.action === "withdraw" && (
        <WithdrawDialog
          key={open.worker.workerProfileId}
          name={open.worker.name}
          workerId={open.worker.workerProfileId}
          district={open.worker.district}
          supervisor={supervisorOf(open.worker)?.name ?? t("noSupervisor")}
          sending={sending}
          problems={problems}
          onConfirm={() => withdraw(open.worker)}
          // Also called as the dialog goes after a success: the message must stay.
          onClose={() => setOpen(null)}
        />
      )}
    </>
  );
}

type FormProps = { sending: boolean; problems: Problem[]; onCancel: () => void };

function Buttons({ sending, disabled, onCancel }: { sending: boolean; disabled?: boolean; onCancel: () => void }) {
  const t = useTranslations("admin");
  return (
    <>
      <button type="submit" className="primary" disabled={sending || disabled}>
        <span aria-hidden="true">💾</span> {t(sending ? "saving" : "save")}
      </button>
      <button type="button" onClick={onCancel} disabled={sending}>
        <span aria-hidden="true">✖️</span> {t("cancel")}
      </button>
    </>
  );
}

function SupervisorForm({
  trades,
  mentors,
  current,
  onSave,
  ...form
}: FormProps & {
  trades: TradeResponse[];
  mentors: MentorSummary[];
  current: MentorSummary | undefined;
  onSave: (mentorProfileId: number) => void;
}) {
  const t = useTranslations("admin");
  const [chosen, setChosen] = useState({
    tradeId: current ? String(current.tradeId) : "",
    mentorId: current ? String(current.mentorProfileId) : "",
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    if (chosen.mentorId) onSave(Number(chosen.mentorId));
  }

  return (
    <form method="post" onSubmit={submit}>
      <SupervisorPicker
        trades={trades}
        mentors={mentors}
        {...chosen}
        emptyLabel={t("problems.supervisor")}
        onChange={(tradeId, mentorId) => setChosen({ tradeId, mentorId })}
        problems={form.problems}
      />
      <Alerts problems={form.problems.filter((p) => p !== "supervisor")} />
      <Buttons sending={form.sending} disabled={!chosen.mentorId} onCancel={form.onCancel} />
    </form>
  );
}

function PinForm({ onSave, sending, problems, onCancel }: FormProps & { onSave: (pin: string) => void }) {
  const t = useTranslations("admin");

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    onSave(String(new FormData(event.currentTarget).get("pin") ?? "").trim());
  }

  return (
    <form method="post" noValidate onSubmit={submit}>
      <Input label={t("newPin")} name="pin" inputMode="numeric" maxLength={6} problems={only(problems, "pin")} />
      <Alerts problems={problems.filter((p) => p !== "pin")} />
      <Buttons sending={sending} onCancel={onCancel} />
    </form>
  );
}
