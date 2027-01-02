// Mirrors of the backend DTOs the screens use (Java records, without any "Dto"
// suffix the brief drops). Instants are ISO-8601 strings. Nested records are
// nested types: QueueItemDto["task"], SkillCardDto["trades"][number].

export type Role = "CUSTOMER" | "WORKER" | "MENTOR" | "ASSESSOR" | "ADMIN";
export type CaptureMode = "SELF" | "ASSISTED";
export type EvidenceStatus = "DRAFT" | "SUBMITTED" | "WITHDRAWN";
export type Decision = "APPROVED" | "REJECTED" | "NEEDS_MORE";
export type AssignmentReason = "PRIMARY" | "SECOND_RATER" | "AUDIT";
export type Level = "NOT_ENOUGH_EVIDENCE" | "SUPERVISED_ONLY" | "LEVEL_2" | "LEVEL_3" | "LEVEL_4";

export type AuthResponse = {
  token: string;
  refreshToken: string;
  userId: number;
  customerId: number | null;
  name: string;
  email: string | null;
  role: Role;
};

/** Fields that don't belong to the caller's role are null. */
export type MyProfile = {
  userId: number;
  role: Role;
  name: string;
  workerProfileId: number | null;
  preferredLanguage: string | null;
  district: string | null;
  mentorProfileId: number | null;
  tradeId: number | null;
};

export type TaskResponse = {
  id: number;
  code: string;
  nameEn: string;
  nameHi: string;
  difficulty: number;
  safetyCritical: boolean;
  nosCode: string | null;
  rubricJson: string | null;
};

export type TradeResponse = {
  id: number;
  code: string;
  nameEn: string;
  nameHi: string;
};

/** A finished job the worker can add photos of. */
export type AttachableBookingDto = {
  id: number;
  skillName: string;
  scheduledDate: string;
  trade: TradeResponse;
  tasks: { id: number; tradeId: number; code: string; nameEn: string; nameHi: string }[];
};

export type SkillResponse = { id: number; name: string; tradeId: number | null };

export type EvidenceDto = {
  id: string;
  workerProfileId: number;
  taskId: number;
  captureMode: CaptureMode;
  capturedByUserId: number;
  status: EvidenceStatus;
  deviceCapturedAt: string | null;
  serverReceivedAt: string;
  submittedAt: string | null;
  note: string | null;
};

export type MediaUploadDto = {
  mediaId: string;
  uploadUrl: string;
  method: string;
  headers: Record<string, string>;
  expiresAt: string;
};

export type QueueItemDto = {
  assignmentId: number;
  evidenceId: string;
  task: {
    code: string;
    nameEn: string;
    nameHi: string;
    rubricJson: string | null;
  };
  captureMode: CaptureMode;
  deviceCapturedAt: string | null;
  serverReceivedAt: string;
  note: string | null;
  dueAt: string;
  overdue: boolean;
  photoUrls: string[];
};

export type AssessmentRequestDto = {
  decision: Decision;
  /** 1–5: required for APPROVED, otherwise absent. */
  rating?: number | null;
  /** 1–5 */
  confidence: number;
  rubricScores?: Record<string, unknown> | null;
  /** Required for REJECTED and NEEDS_MORE. */
  comment?: string | null;
  supersedesId?: number | null;
};

export type SkillCardDto = {
  formulaVersion: string;
  /**
   * The mentor bias model the ratings were corrected with: version "none" and
   * runId null before the first run. Missing from a card saved before the server had one.
   */
  biasModel?: { version: string; runId: number | null };
  experimental: boolean;
  trades: {
    tradeCode: string;
    nameEn: string;
    nameHi: string;
    level: Level;
    tradeScore: number | null;
    safetyCapped: boolean;
    evidenceCount: number;
    tasks: {
      code: string;
      nameEn: string;
      nameHi: string;
      score: number;
      nEff: number;
      levelShown: boolean;
      /** Left out of the skill card; present in the competency explanation. */
      terms?: {
        evidenceId: string;
        ageDays: number;
        recency: number;
        confidence: number;
        weight: number;
        /** Bias-corrected. */
        rating: number;
        /** Before bias correction; an admin's explanation only. */
        rawRating?: number;
      }[];
    }[];
  }[];
};

export type MyEvidenceDto = {
  id: string;
  taskId: number;
  captureMode: CaptureMode;
  status: EvidenceStatus;
  deviceCapturedAt: string | null;
  serverReceivedAt: string;
  submittedAt: string | null;
  note: string | null;
  /** null until the item has settled. */
  outcome: {
    decisions: Decision[];
    meanRating: number | null;
    comments: string[];
  } | null;
};

export type PilotWorker = {
  workerProfileId: number;
  userId: number;
  workerListingId: number;
  name: string;
  district: string;
  supervisingMentorProfileId: number | null;
  /** The consent version they are on. Only an admin's list carries it. */
  activeVersion?: string;
};

export type MentorSummary = {
  mentorProfileId: number;
  userId: number;
  name: string;
  tradeId: number;
};

export type AssessmentBacklogDto = {
  open: {
    evidenceId: string;
    mentorProfileId: number;
    reason: AssignmentReason;
    dueAt: string;
    overdue: boolean;
  }[];
  singleRater: string[];
  unassigned: string[];
};

/**
 * One row of GET /api/v1/admin/collusion-report (spec 4.6), by meanExcess descending.
 * A prompt to look, not a finding. A name is null only if the server cannot find the
 * profile or its login, which should not happen (a withdrawal keeps the user row);
 * the screen then shows the id.
 */
export type CollusionReportRow = {
  mentorProfileId: number;
  mentorName: string | null;
  workerProfileId: number;
  workerName: string | null;
  /** Co-rated items of this worker that this mentor rated: 5 or more. */
  items: number;
  /** Mean of (this mentor's rating − the other raters' mean), on the 1–5 scale; above 1. */
  meanExcess: number;
};

/**
 * GET /api/v1/admin/ops-report. The window is [from, to). openAssignments,
 * overdueAssignments, needsSecondRater and staleDrafts are as of to; the
 * other counts cover the window.
 */
export type OpsReportDto = {
  days: number;
  from: string;
  to: string;
  evidenceSubmitted: number;
  assessmentsRecorded: number;
  openAssignments: number;
  overdueAssignments: number;
  /** Still submitted, wanted a second rater (supervised or audit-sampled), but no other mentor was eligible. */
  needsSecondRater: number;
  staleDrafts: number;
  practicalTestsRecorded: number;
  consentWithdrawals: number;
  /** "none" until a bias model exists. */
  biasModel: string;
  /** When the current bias model was computed; null until one exists. Nightly at 01:00 IST. */
  biasModelComputedAt: string | null;
  turnaround: {
    /** Hours from assignment to first assessment; null when there were none. */
    medianHours: number | null;
    assessments: number;
    perMentor: { mentorProfileId: number; mentorName: string | null; assessments: number; medianHours: number | null }[];
  };
};

export type PracticalTestRequest = {
  workerProfileId: number;
  taskId: number;
  /** The trade's current practical-test list, as the form showed it. */
  listId: number;
  /** 0–100 */
  score: number;
  conductedAt: string;
  notes?: string | null;
};

export type PracticalTestDto = {
  id: number;
  workerProfileId: number;
  taskId: number;
  /** Null only for a test recorded before the lists existed. */
  listId: number | null;
  assessorUserId: number;
  /** 0–100: the assessor's own marks, not the competency score. */
  score: number;
  conductedAt: string;
  notes: string | null;
  createdAt: string;
};

export type ConsentText = {
  version: string;
  language: "hi" | "en";
  text: string;
};

/** Where the signed-in worker's consent stands. activeVersion is null with no active consent. */
export type MyConsent = {
  activeVersion: string | null;
  currentVersion: string;
  upToDate: boolean;
};

/** One version of a trade's practical-test list. A draft has frozenAt and frozenBy null. */
export type PracticalTestListDto = {
  id: number;
  tradeId: number;
  tradeCode: string;
  version: number;
  createdAt: string;
  createdBy: number;
  frozenAt: string | null;
  frozenBy: number | null;
  /** The trade's highest frozen version: the only one tests are recorded against. */
  current: boolean;
  /** Tests recorded under this list. */
  testCount: number;
  /** SHA-256 of the task codes, sorted, one per line: for the deviations log. */
  taskCodesSha256: string;
  /** Codes of the trade's safety-critical tasks that are not on it. */
  missingSafetyCritical: string[];
  /** Easiest first, then by code. */
  tasks: {
    taskId: number;
    code: string;
    nameEn: string;
    nameHi: string;
    difficulty: number;
    safetyCritical: boolean;
  }[];
};

export type BookingStatus = "PENDING" | "CONFIRMED" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED";

/**
 * One of the signed-in worker's own bookings (GET /api/v1/me/bookings). The server
 * sends exactly these fields, and lists a completed or cancelled one for 30 days.
 */
export type MyBookingDto = {
  id: number;
  customerName: string;
  skillName: string;
  /** A date in India, as YYYY-MM-DD. */
  scheduledDate: string;
  durationDays: number;
  /** address and notes are null once the booking is completed or cancelled. */
  address: string | null;
  notes: string | null;
  status: BookingStatus;
  /** The rate and rate × days fixed when the booking was made, paid in cash; null with no rate then. */
  quotedDailyRate?: number | null;
  quotedTotal?: number | null;
};
