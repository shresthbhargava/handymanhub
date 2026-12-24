package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record NewMentorRequestDto(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name cannot exceed 100 characters")
        String name,
        @NotBlank(message = "Phone is required")
        @Pattern(regexp = "^[6-9]\\d{9}$", message = "Phone must be a 10-digit mobile number")
        String phone,
        @NotBlank(message = "PIN is required")
        @Pattern(regexp = "^\\d{6}$", message = "PIN must be 6 digits")
        String pin,
        @NotNull(message = "Trade is required")
        Long tradeId,
        @NotNull(message = "Years of experience is required")
        @Min(value = 0, message = "Years of experience cannot be negative")
        Integer yearsExperience) {
}
