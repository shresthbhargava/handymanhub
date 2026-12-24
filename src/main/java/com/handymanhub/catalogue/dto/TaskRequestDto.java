package com.handymanhub.catalogue.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A new task, or the full replacement of one. code is required to create and
 * cannot be changed afterwards. Sizes are the tasks columns (V16).
 */
public record TaskRequestDto(
        @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,59}$") String code,
        @NotBlank @Size(max = 150) String nameEn,
        @NotBlank @Size(max = 150) String nameHi,
        @NotNull @Min(1) @Max(5) Integer difficulty,
        @NotNull Boolean safetyCritical,
        @Size(max = 30) String nosCode,
        String rubricJson) {}
