"use client";

import { useId, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/Button";
import { Field, INPUT } from "@/components/ui/Field";
import { SaveIcon } from "@/components/ui/icons";
import {
  ADDRESS_MAX,
  isAddressText,
  isLabel,
  isPinCode,
  LABEL_MAX,
  type NewAddress,
  type SavedAddress,
} from "@/lib/api/account";
import { useAccountMessages } from "./useAccountMessages";

type Problem = "label" | "text" | "pincode";

/**
 * A saved address's fields: its name (Home, Shop, or the customer's own), the
 * address and the PIN code. Without `withText` the address is given (the
 * booking form's), and only its name and PIN code are asked.
 */
export function AddressForm({
  initial,
  text: givenText,
  sending,
  onSave,
  onCancel,
  submitLabel,
}: {
  initial?: SavedAddress;
  /** The address itself, when the form doesn't ask for it. */
  text?: string;
  sending: boolean;
  onSave: (address: NewAddress) => void;
  onCancel?: () => void;
  submitLabel?: string;
}) {
  const { m } = useAccountMessages();
  const t = m.addresses;
  const id = useId();
  const presets = [t.labelHome, t.labelShop];
  const startsCustom = initial !== undefined && !presets.includes(initial.label);
  const [choice, setChoice] = useState(initial ? (startsCustom ? "other" : initial.label) : t.labelHome);
  const [custom, setCustom] = useState(startsCustom ? initial!.label : "");
  const [text, setText] = useState(initial?.addressText ?? "");
  const [pincode, setPincode] = useState(initial?.pincode ?? "");
  const [problem, setProblem] = useState<Problem | null>(null);
  const asksText = givenText === undefined;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const label = choice === "other" ? custom : choice;
    const addressText = asksText ? text : givenText;
    if (!isLabel(label)) return setProblem("label");
    if (!isAddressText(addressText)) return setProblem("text");
    if (!isPinCode(pincode)) return setProblem("pincode");
    setProblem(null);
    onSave({ label: label.trim(), addressText: addressText.trim(), pincode: pincode.trim() });
  }

  return (
    <form onSubmit={submit} noValidate className="grid gap-5">
      <div className="grid gap-1.5">
        <label htmlFor={`${id}-label`} className="text-base font-semibold">
          {t.label}
        </label>
        <select id={`${id}-label`} className={INPUT} value={choice} onChange={(event) => setChoice(event.target.value)}>
          {presets.map((preset) => (
            <option key={preset} value={preset}>
              {preset}
            </option>
          ))}
          <option value="other">{t.labelOther}</option>
        </select>
      </div>
      {choice === "other" && (
        <Field
          label={t.labelCustom}
          maxLength={LABEL_MAX}
          value={custom}
          onChange={(event) => setCustom(event.target.value)}
          error={problem === "label" ? t.labelInvalid : undefined}
        />
      )}
      {asksText && (
        <div className="grid gap-1.5">
          <label htmlFor={`${id}-text`} className="text-base font-semibold">
            {t.text}
          </label>
          <textarea
            id={`${id}-text`}
            rows={3}
            maxLength={ADDRESS_MAX}
            autoComplete="street-address"
            aria-describedby={`${id}-text-hint${problem === "text" ? ` ${id}-text-error` : ""}`}
            aria-invalid={problem === "text" ? true : undefined}
            className={INPUT}
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
          <p id={`${id}-text-hint`} className="text-sm text-muted">
            {t.textHint}
          </p>
          {problem === "text" && (
            <p id={`${id}-text-error`} className="text-sm font-semibold text-danger">
              {t.textInvalid}
            </p>
          )}
        </div>
      )}
      {!asksText && problem === "text" && (
        <p role="alert" className="font-semibold text-danger">
          {t.textInvalid}
        </p>
      )}
      <Field
        label={t.pincode}
        inputMode="numeric"
        autoComplete="postal-code"
        maxLength={6}
        value={pincode}
        onChange={(event) => setPincode(event.target.value)}
        error={problem === "pincode" ? t.pincodeInvalid : undefined}
      />
      <div className="grid gap-3 sm:flex">
        <Button type="submit" variant="primary" disabled={sending}>
          <SaveIcon className="size-5 shrink-0" />
          {submitLabel ?? t.save}
        </Button>
        {onCancel && (
          <Button variant="secondary" onClick={onCancel}>
            {t.cancel}
          </Button>
        )}
      </div>
    </form>
  );
}
