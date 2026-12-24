package com.handymanhub.evidence.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** workerProfileId is for mentors; a worker's own is implied. */
public record EvidenceRequestDto(
        Long workerProfileId,
        @NotNull Long taskId,
        Instant deviceCapturedAt,
        @Size(max = 500) String note) {}
