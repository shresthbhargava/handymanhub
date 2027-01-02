package com.handymanhub.marketplace.dto.response;

import java.time.LocalDateTime;

/** A review as the customer who wrote it reads it back: which booking it is for. */
public record OwnReviewDto(
        Long id,
        Long bookingId,
        Integer rating,
        Integer punctuality,
        Integer workQuality,
        Integer behaviour,
        Integer cleanliness,
        String comment,
        LocalDateTime createdAt) {
}
