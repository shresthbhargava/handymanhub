package com.handymanhub.assessment.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * open: assignments still to be done. singleRater: evidence with only one
 * assignment. unassigned: submitted evidence with none.
 */
public record AssessmentBacklogDto(List<Open> open, List<UUID> singleRater, List<UUID> unassigned) {

    public record Open(UUID evidenceId, Long mentorProfileId, String reason, Instant dueAt, boolean overdue) {}
}
