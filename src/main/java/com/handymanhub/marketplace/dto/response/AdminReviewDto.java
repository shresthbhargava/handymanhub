package com.handymanhub.marketplace.dto.response;

import java.time.Instant;
import java.time.LocalDateTime;

/** A review as an admin moderates it, hidden ones included. */
public record AdminReviewDto(
        Long id,
        Long workerId,
        String workerName,
        String reviewerName,
        Integer rating,
        Integer punctuality,
        Integer workQuality,
        Integer behaviour,
        Integer cleanliness,
        String comment,
        LocalDateTime createdAt,
        boolean hidden,
        Instant hiddenAt) {
}
