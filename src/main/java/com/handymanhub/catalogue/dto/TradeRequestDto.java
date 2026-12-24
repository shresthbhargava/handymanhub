package com.handymanhub.catalogue.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Sizes are the trades columns (V16); the code column is shorter than the pattern allows.
public record TradeRequestDto(
        @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,59}$") String code,
        @NotBlank @Size(max = 100) String nameEn,
        @NotBlank @Size(max = 100) String nameHi) {}
