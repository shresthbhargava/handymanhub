package com.handymanhub.evidence.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * workerProfileId is for mentors; a worker's own is implied. bookingId names the
 * finished job the photos are of, and then customerAgreedToPhotos must be true.
 */
public record EvidenceRequestDto(
        Long workerProfileId,
        @NotNull Long taskId,
        Instant deviceCapturedAt,
        @Size(max = 500) String note,
        Long bookingId,
        Boolean customerAgreedToPhotos) {}
