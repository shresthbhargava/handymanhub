package com.handymanhub.marketplace.dto.response;

import com.handymanhub.marketplace.model.ProblemReport.Category;
import com.handymanhub.marketplace.model.ProblemReport.Status;

import java.time.Instant;

/** One of the customer's own reports, and where it stands. */
public record MyProblemReportDto(Long id, Long bookingId, Category category, String description, Status status,
                                 Instant createdAt, Instant updatedAt) {}
