/**
 * Whether this build offers the worker a passport: NEXT_PUBLIC_PASSPORT_ENABLED
 * is exactly "true". Anything else is off, as the pilot server is: passports
 * stay off there until a consent version covers sharing one.
 */
export function passportsEnabled(value: string | undefined = process.env.NEXT_PUBLIC_PASSPORT_ENABLED): boolean {
  return value === "true";
}
