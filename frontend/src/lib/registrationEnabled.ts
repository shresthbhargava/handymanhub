/**
 * Whether this build offers customer sign-up (/register/):
 * NEXT_PUBLIC_REGISTRATION_ENABLED is exactly "true". Anything else is off, as
 * the pilot server is. The server's own switch still decides: a closed one
 * refuses the sign-up, and the page says so.
 */
export function registrationEnabled(value: string | undefined = process.env.NEXT_PUBLIC_REGISTRATION_ENABLED): boolean {
  return value === "true";
}
