package com.handymanhub.assessment.dto;

import com.handymanhub.assessment.Decision;

import java.time.Instant;
import java.util.UUID;

/** A recorded assessment, as returned to the mentor who gave it. */
public record AssessmentDto(Long id, UUID evidenceId, Decision decision, Integer rating, int confidence,
                            String comment, Long supersedesId, Instant createdAt) {}
