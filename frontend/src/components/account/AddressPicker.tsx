"use client";

import Link from "next/link";
import { useEffect, useId, useMemo, useState } from "react";
import { Notice } from "@/components/ui/Notice";
import { INPUT } from "@/components/ui/Field";
import { accountApi, failureOf, MAX_ADDRESSES, type NewAddress, type SavedAddress } from "@/lib/api/account";
import { useServices } from "@/lib/services";
import { AddressForm } from "./AddressForm";
import { useAccountMessages } from "./useAccountMessages";

/** The customer's saved addresses, or null until read; an empty list if they couldn't be. */
function useSavedAddresses(userId: number) {
  const { api } = useServices();
  const client = useMemo(() => accountApi(api, userId), [api, userId]);
  const [addresses, setAddresses] = useState<SavedAddress[] | null>(null);
  useEffect(() => {
    let current = true;
    client.addresses().then(
      (list) => current && setAddresses(list),
      (e) => {
        // The booking form works without them: the address is typed instead.
        console.warn("No saved addresses", e);
        if (current) setAddresses([]);
      },
    );
    return () => {
      current = false;
    };
  }, [client]);
  return { client, addresses };
}

/**
 * "Use a saved address": fills the booking form's address with one's text. The
 * booking keeps that copy, so a later change to the saved one never moves it.
 * Nothing shows until there is one to pick.
 */
export function AddressPicker({ userId, onPick }: { userId: number; onPick: (text: string) => void }) {
  const { m } = useAccountMessages();
  const t = m.picker;
  const id = useId();
  const { addresses } = useSavedAddresses(userId);
  if (!addresses || addresses.length === 0) return null;
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="text-base font-semibold">
        {t.use}
      </label>
      <select
        id={id}
        className={INPUT}
        defaultValue=""
        onChange={(event) => {
          const picked = addresses.find((each) => String(each.id) === event.target.value);
          if (picked) onPick(picked.addressText);
        }}
      >
        <option value="" disabled>
          {t.choose}
        </option>
        {addresses.map((each) => (
          <option key={each.id} value={each.id}>
            {each.label}
          </option>
        ))}
      </select>
      <Link href="/customer/addresses/" className="justify-self-start text-sm font-semibold text-link">
        {t.manage}
      </Link>
    </div>
  );
}

/** After booking: offers to save the address just used, unless it is saved already or five are. */
export function SaveThisAddress({ userId, text }: { userId: number; text: string }) {
  const { m } = useAccountMessages();
  const t = m.picker;
  const { client, addresses } = useSavedAddresses(userId);
  const [sending, setSending] = useState(false);
  const [done, setDone] = useState(false);
  const [failed, setFailed] = useState<string | null>(null);

  const trimmed = text.trim();
  if (done)
    return (
      <Notice tone="ok" role="status" className="mt-6">
        {t.saved}
      </Notice>
    );
  if (!addresses || trimmed === "" || addresses.some((each) => each.addressText === trimmed)) return null;
  if (addresses.length >= MAX_ADDRESSES) return null;

  async function save(address: NewAddress) {
    setSending(true);
    setFailed(null);
    try {
      await client.saveAddress(address);
      setDone(true);
    } catch (e) {
      console.warn("Could not save the address", e);
      const why = failureOf(e);
      setFailed(why === "conflict" ? t.full : why === "offline" ? m.account.offline : m.account.error);
    } finally {
      setSending(false);
    }
  }

  return (
    <section aria-labelledby="save-address" className="mt-8 grid gap-4 border-t border-line pt-6">
      <h2 id="save-address" className="text-lg font-bold">
        {t.saveTitle}
      </h2>
      <p className="whitespace-pre-wrap text-muted">{trimmed}</p>
      <AddressForm text={trimmed} sending={sending} submitLabel={t.save} onSave={(address) => void save(address)} />
      {failed && (
        <Notice tone="danger" role="alert">
          {failed}
        </Notice>
      )}
    </section>
  );
}
