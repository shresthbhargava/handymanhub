package com.handymanhub.marketplace.dto.request;

import com.handymanhub.marketplace.model.ProblemReport.Status;
import jakarta.validation.constraints.NotNull;

/** An admin moves a report to OPEN, REVIEWING or RESOLVED. */
public record ProblemStatusRequestDto(@NotNull(message = "Status is required") Status status) {}
