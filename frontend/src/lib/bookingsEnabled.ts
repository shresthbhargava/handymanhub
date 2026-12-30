/**
 * Whether this build offers the worker "My bookings": NEXT_PUBLIC_BOOKINGS_ENABLED
 * is exactly "true". Anything else is off, as the pilot server is.
 */
export function bookingsEnabled(value: string | undefined = process.env.NEXT_PUBLIC_BOOKINGS_ENABLED): boolean {
  return value === "true";
}
