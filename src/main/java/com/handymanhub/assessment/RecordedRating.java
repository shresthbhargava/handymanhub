package com.handymanhub.assessment;

import java.time.Instant;
import java.util.UUID;

/**
 * One assessment row. assignmentReason is the name of the reason that mentor was
 * assigned to that item; rating is null unless the decision is APPROVED;
 * superseded rows are those a later one replaced.
 */
public record RecordedRating(UUID evidenceId, Long mentorProfileId, String assignmentReason, Decision decision,
                             Integer rating, int confidence, Instant at, boolean superseded) {}
