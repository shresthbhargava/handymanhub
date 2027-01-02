/** The customer's services home, where a signed-in customer lands with the marketplace open. */
export const CUSTOMER_HOME = "/customer/home/";
/** The find-a-worker screen: it reads `skill` (an id from /api/v1/skills) and `pincode`. */
export const CUSTOMER_FIND = "/customer/";

export type HomeTradeKey = "electrician" | "plumber" | "mason" | "carpenter" | "painter";

/**
 * The trades the home offers, each by its name in /api/v1/skills (the list the
 * find screen chooses from; V7's seed). Their ids are the server's, so they are
 * looked up by name once the list has loaded.
 */
export const HOME_TRADES: readonly { key: HomeTradeKey; skill: string }[] = [
  { key: "electrician", skill: "Electrician" },
  { key: "plumber", skill: "Plumber" },
  { key: "mason", skill: "Mason" },
  { key: "carpenter", skill: "Carpenter" },
  { key: "painter", skill: "Painter" },
];

export type PopularJobKey = "ceilingFan" | "mcb" | "tap" | "plaster" | "doorFrame" | "paintRoom";

/**
 * Common jobs: the electrician's two are the catalogue's tasks (ELEC_CEILING_FAN,
 * ELEC_MCB_REPLACE); the rest come from each skill's description in the skills list.
 */
export const POPULAR_JOBS: readonly { key: PopularJobKey; trade: HomeTradeKey }[] = [
  { key: "ceilingFan", trade: "electrician" },
  { key: "mcb", trade: "electrician" },
  { key: "tap", trade: "plumber" },
  { key: "plaster", trade: "mason" },
  { key: "doorFrame", trade: "carpenter" },
  { key: "paintRoom", trade: "painter" },
];

export type Area =
  | { kind: "pincode"; pincode: string }
  | { kind: "area"; area: string }
  | { kind: "invalid"; problem: "empty" | "pincodeDigits" };

/** What was typed in the area box: six digits are a PIN code, words are an area. */
export function readArea(input: string): Area {
  const text = input.trim().replace(/\s+/g, " ");
  const digits = text.replace(/\s/g, "");
  if (/^\d+$/.test(digits)) {
    return digits.length === 6 ? { kind: "pincode", pincode: digits } : { kind: "invalid", problem: "pincodeDigits" };
  }
  if (text.length < 2) return { kind: "invalid", problem: "empty" };
  return { kind: "area", area: text };
}

export type FindQuery = { skillId?: number; trade?: string; pincode?: string; area?: string };

/**
 * The find screen's address for this query. `skill` and `pincode` are what it
 * reads today; `trade` (a skill's name, for when its id is not known) and `area`
 * (free text) are carried for it to pick up.
 */
export function findHref({ skillId, trade, pincode, area }: FindQuery): string {
  const params = new URLSearchParams();
  if (skillId !== undefined) params.set("skill", String(skillId));
  if (trade) params.set("trade", trade);
  if (pincode) params.set("pincode", pincode);
  if (area) params.set("area", area);
  const query = params.toString();
  return query ? `${CUSTOMER_FIND}?${query}` : CUSTOMER_FIND;
}

/** The id of the skill with this name in the skills list, if it has loaded and has it. */
export function skillIdFor(skills: readonly { id: number; name: string }[] | null, name: string): number | undefined {
  const wanted = name.trim().toLowerCase();
  return skills?.find((skill) => skill.name.trim().toLowerCase() === wanted)?.id;
}
