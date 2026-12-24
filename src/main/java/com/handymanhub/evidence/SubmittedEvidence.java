package com.handymanhub.evidence;

import java.time.Instant;
import java.util.UUID;

/** A submitted, not withdrawn, evidence item. submittedAt is server time. */
public record SubmittedEvidence(UUID id, Long taskId, Instant submittedAt) {}
