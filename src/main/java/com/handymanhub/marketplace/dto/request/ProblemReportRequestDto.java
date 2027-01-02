package com.handymanhub.marketplace.dto.request;

import com.handymanhub.marketplace.model.ProblemReport.Category;
import jakarta.validation.constraints.NotNull;

/**
 * A problem to report: optionally about one of the customer's own bookings, a
 * category, and 10 to 1000 characters once trimmed (checked by the service).
 */
public record ProblemReportRequestDto(Long bookingId,
                                      @NotNull(message = "Category is required") Category category,
                                      @NotNull(message = "Description is required") String description) {

    // Never the description.
    @Override
    public String toString() {
        return "ProblemReportRequestDto[bookingId=" + bookingId + ", category=" + category + "]";
    }
}
