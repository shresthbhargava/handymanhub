package com.handymanhub.assessment;

import java.util.UUID;

/** Published inside the transaction that records an assessment, first or revised. */
public record AssessmentRecorded(Long assessmentId, UUID evidenceId, Long mentorProfileId, Decision decision) {}
