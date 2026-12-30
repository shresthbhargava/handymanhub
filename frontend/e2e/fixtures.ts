import { randomBytes, randomInt, randomUUID } from "node:crypto";

// Seeds the pilot's people through the real API, as the coordinator would.
// Plain fetch, not the app. Everything is new on every call.

const API = "http://localhost:8081";

export const ADMIN = { email: "admin@e2e.local", password: "E2eAdmin123!" };

export type Person = { name: string; phone: string; pin: string };

const digits = (count: number) =>
  Array.from({ length: count }, () => randomInt(10)).join("");

function person(role: string): Person {
  return {
    name: `E2E ${role} ${randomBytes(3).toString("hex")}`,
    // The backend accepts Indian mobile numbers: ten digits, the first 6-9.
    phone: `${randomInt(6, 10)}${digits(9)}`,
    pin: digits(6),
  };
}

export async function api<T>(method: string, path: string, body?: unknown, token?: string): Promise<T> {
  const response = await fetch(API + path, {
    method,
    headers: {
      ...(body !== undefined && { "Content-Type": "application/json" }),
      ...(token && { Authorization: `Bearer ${token}` }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) throw new Error(`${method} ${path} answered ${response.status}: ${text}`);
  return JSON.parse(text) as T;
}

/** A token from a fresh PIN login, for reading what the server holds. */
export async function pinToken({ phone, pin }: Pick<Person, "phone" | "pin">) {
  return (await api<{ token: string }>("POST", "/api/v1/auth/pin-login", { phone, pin })).token;
}

/**
 * A new trade with one task on a frozen practical-test list, two mentors, an
 * assessor and a consenting worker. A practical test can be recorded only
 * against the trade's current list, dated from list.frozenAt on.
 */
export async function seedPilot() {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const admin = <T>(path: string, body: unknown) => api<T>("POST", path, body, token);

  const suffix = randomBytes(4).toString("hex").toUpperCase();
  const trade = await admin<{ id: number; code: string; nameHi: string }>("/api/v1/admin/trades", {
    code: `E2E_${suffix}`,
    nameEn: "House wiring",
    nameHi: "घरेलू वायरिंग",
  });
  // Unique, so a test can tell this task's tile from other seeds'.
  const taskNameHi = `दीवार सॉकेट लगाना ${suffix}`;
  const task = await admin<{ id: number; code: string }>(`/api/v1/admin/trades/${trade.code}/tasks`, {
    code: `E2E_TASK_${suffix}`,
    nameEn: "Install a wall socket",
    nameHi: taskNameHi,
    difficulty: 3,
    safetyCritical: false,
    rubricJson: JSON.stringify([
      { id: "r1", textEn: "Correct polarity", textHi: "सही ध्रुवता" },
      { id: "r2", textEn: "Neat finish", textHi: "साफ़ फिनिश" },
    ]),
  });
  // Frozen first, so that as much time as possible lies between it and the tests.
  const draft = await admin<{ id: number }>("/api/v1/admin/practical-test-lists", {
    tradeId: trade.id,
    taskIds: [task.id],
  });
  const list = await admin<{ id: number; version: number; frozenAt: string }>(
    `/api/v1/admin/practical-test-lists/${draft.id}/freeze`,
    {},
  );

  const mentor = async () => {
    const who = person("Mentor");
    const created = await admin<{ userId: number; mentorProfileId: number }>("/api/v1/admin/mentors", {
      ...who,
      tradeId: trade.id,
      yearsExperience: 8,
    });
    return { ...who, userId: created.userId, mentorProfileId: created.mentorProfileId };
  };
  const mentors = [await mentor(), await mentor()];

  const assessor = person("Assessor");
  await admin("/api/v1/admin/assessors", assessor);

  const consent = await api<{ version: string }>("GET", "/api/v1/consent/current?lang=hi");
  const worker = person("Worker");
  const listing = await admin<{ id: number }>("/api/v1/workers", {
    name: worker.name,
    phone: worker.phone,
    dailyRate: 650,
  });
  const onboarded = await admin<{ userId: number; workerProfileId: number }>("/api/v1/admin/workers", {
    ...worker,
    workerId: listing.id,
    supervisingMentorProfileId: mentors[0].mentorProfileId,
    district: "Bhopal",
    preferredLanguage: "hi",
    consent: { version: consent.version, language: "hi", method: "SELF" },
  });

  return {
    trade,
    task: { ...task, nameHi: taskNameHi },
    list,
    mentors,
    assessor,
    worker: {
      ...worker,
      userId: onboarded.userId,
      workerProfileId: onboarded.workerProfileId,
      workerListingId: listing.id,
    },
  };
}

/** A booking of this listing for today in India, made by the admin for a new customer. */
export async function bookWorker(workerListingId: number, customerName: string) {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomUUID();
  const customer = await api<{ customerId: number }>("POST", "/api/v1/auth/register", {
    name: customerName,
    email: `customer-${suffix}@e2e.local`,
    password: `E2e-${suffix}`,
  });
  const skill = await api<{ id: number }>(
    "POST",
    "/api/v1/skills",
    { name: `E2E skill ${suffix}`, category: "E2E" },
    token,
  );
  return api<{ id: number }>(
    "POST",
    "/api/v1/bookings",
    {
      customerId: customer.customerId,
      workerId: workerListingId,
      skillId: skill.id,
      // A job can't start before its date, which the server reads in India.
      scheduledDate: new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date()),
      address: "7 Arera Colony, Bhopal",
    },
    token,
  );
}

/** One more assessor, for tests that need two. */
export async function seedAssessor(): Promise<Person> {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const assessor = person("Assessor");
  await api("POST", "/api/v1/admin/assessors", assessor, token);
  return assessor;
}

type Pilot = Awaited<ReturnType<typeof seedPilot>>;

/** One submitted item with one photo, sent as the worker's phone would send it. */
export async function submitEvidence({ worker, task }: Pilot, photo: Buffer) {
  const token = await pinToken(worker);
  const path = `/api/v1/evidence/${randomUUID()}`;
  await api("PUT", path, { taskId: task.id, deviceCapturedAt: new Date().toISOString() }, token);
  const mediaId = randomUUID();
  const upload = await api<{ uploadUrl: string; method: string; headers: Record<string, string> }>(
    "POST",
    `${path}/media-uploads`,
    { mediaId, contentType: "image/jpeg", bytes: photo.length },
    token,
  );
  const stored = await fetch(upload.uploadUrl, {
    method: upload.method,
    headers: upload.headers,
    body: new Uint8Array(photo),
  });
  if (!stored.ok) throw new Error(`Photo upload answered ${stored.status}`);
  await api("POST", `${path}/submit`, undefined, token);
  return path.split("/").pop()!;
}

/** A mentor's verdict on one item. */
export async function assess(
  mentor: Person,
  evidenceId: string,
  verdict: { decision: "APPROVED" | "REJECTED" | "NEEDS_MORE"; rating?: number; comment?: string },
) {
  const token = await pinToken(mentor);
  await api("POST", `/api/v1/evidence/${evidenceId}/assessments`, { confidence: 4, ...verdict }, token);
}

/**
 * Waits until a whole minute has begun since `instant`. A test typed into the
 * assessor's form is to the minute, and may not be dated before its list was
 * frozen: the current minute is then a time the form can send.
 */
export async function waitForMinuteAfter(instant: string) {
  const minute = 60_000;
  const next = Math.ceil(Date.parse(instant) / minute) * minute;
  const wait = next + 500 - Date.now();
  if (wait > 0) await new Promise((resolve) => setTimeout(resolve, wait));
}
