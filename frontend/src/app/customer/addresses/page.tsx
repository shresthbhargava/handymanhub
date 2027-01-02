"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { AddressForm } from "@/components/account/AddressForm";
import { fill, useAccountMessages } from "@/components/account/useAccountMessages";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button } from "@/components/ui/Button";
import { MapPinIcon, PencilIcon, PlusIcon, RetryIcon, TrashIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, ROW, ROWS, Screen, Title } from "@/components/ui/Screen";
import { accountApi, failureOf, MAX_ADDRESSES, type NewAddress, type SavedAddress } from "@/lib/api/account";
import { classify } from "@/lib/api/errors";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

/** The customer's saved addresses: up to five, to pick from when booking. */
export default function CustomerAddressesPage() {
  return (
    <CustomerGate>
      <Addresses />
    </CustomerGate>
  );
}

function Addresses() {
  const customer = useCustomer();
  return customer ? <AddressesFor customer={customer} /> : <Loading />;
}

type Note = { tone: "ok" | "danger" | "offline"; text: string };

function AddressesFor({ customer: { session } }: { customer: Customer }) {
  const { m } = useAccountMessages();
  const t = m.addresses;
  const tAccount = m.account;
  const { api } = useServices();
  const online = useIsOnline();
  const client = useMemo(() => accountApi(api, session.userId), [api, session.userId]);
  const load = useCallback(() => client.addresses(), [client]);
  const [loaded, retry] = useLoad(load);
  const [list, setList] = useState<SavedAddress[] | null>(null);
  // "new", an address's id, or nothing open.
  const [editing, setEditing] = useState<"new" | number | null>(null);
  const [deleting, setDeleting] = useState<number | null>(null);
  const [sending, setSending] = useState(false);
  const [note, setNote] = useState<Note | null>(null);

  // A fresh list replaces what this screen changed.
  useEffect(() => {
    if (loaded.state !== "done") return;
    queueMicrotask(() => setList(loaded.data));
  }, [loaded]);

  function fail(e: unknown) {
    console.warn("Could not change the saved addresses", e);
    const why = failureOf(e);
    setNote(
      why === "offline"
        ? { tone: "offline", text: tAccount.offline }
        : why === "conflict"
          ? { tone: "danger", text: t.full }
          : { tone: "danger", text: tAccount.error },
    );
  }

  async function save(address: NewAddress) {
    const target = editing;
    setSending(true);
    setNote(null);
    try {
      if (target === "new") {
        const saved = await client.saveAddress(address);
        setList((all) => [...(all ?? []), saved]);
      } else if (typeof target === "number") {
        const saved = await client.updateAddress(target, address);
        setList((all) => (all ?? []).map((each) => (each.id === target ? saved : each)));
      }
      setEditing(null);
      setNote({ tone: "ok", text: t.saved });
    } catch (e) {
      fail(e);
    } finally {
      setSending(false);
    }
  }

  async function remove(id: number) {
    setSending(true);
    setNote(null);
    try {
      await client.deleteAddress(id);
      setList((all) => (all ?? []).filter((each) => each.id !== id));
      setDeleting(null);
      setNote({ tone: "ok", text: t.deleted });
    } catch (e) {
      fail(e);
    } finally {
      setSending(false);
    }
  }

  const header = (
    <>
      <BackLink href="/customer/account/">{t.back}</BackLink>
      <Title>{t.title}</Title>
    </>
  );

  if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    return (
      <Screen word="customer">
        {header}
        <Notice tone={offline ? "offline" : "danger"} role="alert">
          {offline ? tAccount.offline : t.failed}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {tAccount.retry}
        </Button>
      </Screen>
    );
  }
  const addresses = list ?? (loaded.state === "done" ? loaded.data : null);
  if (!addresses)
    return (
      <Screen word="customer">
        {header}
        <Loading inline />
      </Screen>
    );

  const full = addresses.length >= MAX_ADDRESSES;
  return (
    <Screen word="customer">
      {header}
      <p className="max-w-prose text-muted">{t.lead}</p>
      <p className="mt-2 font-semibold">{fill(t.count, { count: addresses.length })}</p>
      <div aria-live="polite">
        {sending && <p className="mt-4 text-muted">{tAccount.sending}</p>}
        {note && (
          <Notice tone={note.tone} role={note.tone === "ok" ? "status" : "alert"} className="mt-4">
            {note.text}
          </Notice>
        )}
      </div>

      {addresses.length === 0 && <p className="mt-5 text-muted">{t.empty}</p>}
      {addresses.length > 0 && (
        <ul className={`mt-5 ${ROWS}`}>
          {addresses.map((address) => (
            <li key={address.id} className={`${ROW} grid gap-3`}>
              {editing === address.id ? (
                <AddressForm
                  initial={address}
                  sending={sending}
                  onSave={(next) => void save(next)}
                  onCancel={() => setEditing(null)}
                />
              ) : (
                <>
                  <div className="flex items-start gap-3">
                    <MapPinIcon className="mt-1 size-5 shrink-0 text-muted" />
                    <div className="min-w-0">
                      <strong className="block font-display text-lg font-bold wrap-break-word">{address.label}</strong>
                      <p className="whitespace-pre-wrap wrap-break-word">{address.addressText}</p>
                      <p className="text-muted tabular-nums">{address.pincode}</p>
                    </div>
                  </div>
                  {deleting === address.id ? (
                    <section
                      role="group"
                      aria-label={fill(t.confirmDelete, { label: address.label })}
                      className="grid gap-3 rounded-md border-2 border-ink p-4"
                    >
                      <p className="font-semibold">{fill(t.confirmDelete, { label: address.label })}</p>
                      <div className="grid gap-3 sm:grid-cols-2">
                        <Button variant="danger" disabled={sending || !online} onClick={() => void remove(address.id)}>
                          {t.yesDelete}
                        </Button>
                        <Button variant="secondary" onClick={() => setDeleting(null)}>
                          {t.keep}
                        </Button>
                      </div>
                    </section>
                  ) : (
                    <div className="flex flex-wrap gap-3">
                      <Button
                        variant="secondary"
                        size="compact"
                        disabled={!online}
                        onClick={() => {
                          setNote(null);
                          setDeleting(null);
                          setEditing(address.id);
                        }}
                      >
                        <PencilIcon className="size-5 shrink-0" />
                        {t.edit}
                      </Button>
                      <Button
                        variant="danger"
                        size="compact"
                        disabled={!online}
                        onClick={() => {
                          setNote(null);
                          setEditing(null);
                          setDeleting(address.id);
                        }}
                      >
                        <TrashIcon className="size-5 shrink-0" />
                        {t.delete}
                      </Button>
                    </div>
                  )}
                </>
              )}
            </li>
          ))}
        </ul>
      )}

      <div className="mt-8">
        {editing === "new" ? (
          <section aria-labelledby="address-new" className="grid gap-4">
            <h2 id="address-new" className="text-lg font-bold">
              {t.add}
            </h2>
            <AddressForm sending={sending} onSave={(next) => void save(next)} onCancel={() => setEditing(null)} />
          </section>
        ) : full ? (
          <Notice tone="info">{t.full}</Notice>
        ) : (
          <Button
            variant="primary"
            disabled={!online}
            onClick={() => {
              setNote(null);
              setDeleting(null);
              setEditing("new");
            }}
          >
            <PlusIcon className="size-5 shrink-0" />
            {t.add}
          </Button>
        )}
      </div>
    </Screen>
  );
}
