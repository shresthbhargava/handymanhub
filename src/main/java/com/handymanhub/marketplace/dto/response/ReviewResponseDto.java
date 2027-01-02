package com.handymanhub.marketplace.dto.response;

import java.time.LocalDateTime;

/**
 * A review as anyone may read it: on a worker's profile and on the worker's own
 * feedback screen. The reviewer is a first name and a last initial only
 * ("Meena S."), and neither the customer's id nor the booking is named.
 * reviewerName is null when the customer gave no usable name.
 */
public record ReviewResponseDto(
        Long id,
        Integer rating,
        Integer punctuality,
        Integer workQuality,
        Integer behaviour,
        Integer cleanliness,
        String comment,
        String reviewerName,
        LocalDateTime createdAt) {
}
