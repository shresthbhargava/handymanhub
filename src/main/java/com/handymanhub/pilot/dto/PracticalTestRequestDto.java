package com.handymanhub.pilot.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record PracticalTestRequestDto(
        @NotNull Long workerProfileId,
        @NotNull Long taskId,
        // The practical-test list the assessor's form showed: it must be the
        // trade's current list, or the form is out of date.
        @NotNull Long listId,
        @NotNull @Min(0) @Max(100) Integer score,
        @NotNull Instant conductedAt,
        @Size(max = 1000) String notes) {}
