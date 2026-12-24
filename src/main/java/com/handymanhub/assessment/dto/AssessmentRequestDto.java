package com.handymanhub.assessment.dto;

import com.handymanhub.assessment.Decision;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * rating: required for APPROVED, otherwise absent. comment: required for
 * REJECTED and NEEDS_MORE. supersedesId: the caller's own assessment being revised.
 */
public record AssessmentRequestDto(
        @NotNull Decision decision,
        @Min(1) @Max(5) Integer rating,
        @NotNull @Min(1) @Max(5) Integer confidence,
        Map<String, Object> rubricScores,
        @Size(max = 1000) String comment,
        Long supersedesId) {}
