package com.handymanhub.assessment;

import java.time.Instant;

/** One rater's live assessment. rating is null unless the decision is APPROVED. */
public record RaterAssessment(Long mentorProfileId, Decision decision, Integer rating, int confidence, Instant at) {}
