package com.handymanhub.marketplace;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A booking as other modules see it: no customer, address or notes.
 * workerListingId is null for a contractor's booking, tradeId while the skill is
 * not linked to a trade, completedAt unless the end of the job was recorded.
 * status is the booking's status by name.
 */
public record CompletedBooking(Long id, Long workerListingId, Long tradeId, Instant completedAt, String status,
                               String skillName, LocalDate scheduledDate) {

    public boolean isCompleted() {
        return "COMPLETED".equals(status);
    }
}
