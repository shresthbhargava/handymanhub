// The backend's own rule: ten digits, the first 6-9.
export const PHONE = /^[6-9]\d{9}$/;

/**
 * The ten digits of an Indian mobile number as people write it: "+91 98765 43210"
 * or "098765 43210". Anything else comes back unchanged enough to fail PHONE.
 */
export function normalizePhone(typed: string): string {
  const compact = typed.replace(/[\s-]/g, "");
  return compact.replace(/^(\+91|91(?=\d{10}$)|0(?=\d{10}$))/, "");
}

// Six digits (the backend's rule).
export const PIN = /^\d{6}$/;
