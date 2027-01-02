package com.handymanhub.marketplace.dto.response;

/**
 * A worker's customer rating: the overall average (0 with no reviews) and how
 * many reviews it is from, and the average of each part of the detailed rating,
 * each over the reviews that gave it (null when none did). Hidden reviews count
 * nowhere. Averages are rounded to one decimal.
 *
 * <p>This is only what customers said. It is never mixed with the mentor-verified
 * skill scores, which are kept and shown apart.
 */
public record RatingSummaryDto(
        double averageRating,
        long totalReviews,
        Double punctuality,
        Double workQuality,
        Double behaviour,
        Double cleanliness) {

    public static RatingSummaryDto none() {
        return new RatingSummaryDto(0.0, 0, null, null, null, null);
    }
}
