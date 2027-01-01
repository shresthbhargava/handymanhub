/**
 * Whether this build offers the customer screens: NEXT_PUBLIC_MARKETPLACE_ENABLED
 * is exactly "true". Anything else is off, as the pilot server is.
 */
export function marketplaceEnabled(value: string | undefined = process.env.NEXT_PUBLIC_MARKETPLACE_ENABLED): boolean {
  return value === "true";
}
