/**
 * Rupees as the screens show them: Indian grouping (₹1,40,000), paise only
 * when there are any. The server fixes a booking's price; this only shows it.
 */
export function rupees(amount: number | string, locale: string): string {
  const value = Number(amount);
  return new Intl.NumberFormat(`${locale}-IN`, {
    style: "currency",
    currency: "INR",
    minimumFractionDigits: Number.isInteger(value) ? 0 : 2,
    maximumFractionDigits: 2,
  }).format(value);
}

/**
 * The estimate a booking form shows: the daily rate, in paise, times the days,
 * as the server will quote it (rounded to the paisa first). Null without a rate
 * or a valid number of days.
 */
export function estimate(dailyRate: number | string | null | undefined, days: number): number | null {
  if (dailyRate === null || dailyRate === undefined || dailyRate === "") return null;
  const rate = Number(dailyRate);
  if (!Number.isFinite(rate) || !Number.isInteger(days) || days < 1 || days > 365) return null;
  return (Math.round(rate * 100) * days) / 100;
}
