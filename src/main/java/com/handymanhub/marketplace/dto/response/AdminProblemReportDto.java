package com.handymanhub.marketplace.dto.response;

import com.handymanhub.marketplace.model.ProblemReport.Category;
import com.handymanhub.marketplace.model.ProblemReport.Status;

import java.time.Instant;

/**
 * A report as an admin reads it: who sent it and the booking it is about, by
 * name, never by phone or email.
 */
public record AdminProblemReportDto(Long id, Long bookingId, String customerName, String workerName,
                                    String skillName, Category category, String description, Status status,
                                    Instant createdAt, Instant updatedAt) {}
