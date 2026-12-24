package com.handymanhub.scoring;

import com.handymanhub.assessment.EvidenceRatings;

import java.time.Instant;
import java.util.UUID;

/** One submitted evidence item and where its assessments stand. submittedAt is server time. */
public record EvidenceInput(UUID evidenceId, Instant submittedAt, EvidenceRatings ratings) {}
