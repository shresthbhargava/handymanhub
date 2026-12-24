package com.handymanhub.identity.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** workerId is an existing marketplace listing; the supervising mentor is optional. */
public record NewWorkerRequestDto(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name cannot exceed 100 characters")
        String name,
        @NotBlank(message = "Phone is required")
        @Pattern(regexp = "^[6-9]\\d{9}$", message = "Phone must be a 10-digit mobile number")
        String phone,
        @NotBlank(message = "PIN is required")
        @Pattern(regexp = "^\\d{6}$", message = "PIN must be 6 digits")
        String pin,
        @NotNull(message = "Worker listing is required")
        Long workerId,
        Long supervisingMentorProfileId,
        @NotBlank(message = "District is required")
        @Size(max = 80, message = "District cannot exceed 80 characters")
        String district,
        @NotBlank(message = "Preferred language is required")
        String preferredLanguage,
        @NotNull(message = "Consent is required")
        @Valid
        ConsentDto consent) {

    // method is a String so a bad value is a 400, not an unreadable-body 500.
    public record ConsentDto(
            @NotBlank(message = "Consent version is required")
            String version,
            @NotBlank(message = "Consent language is required")
            String language,
            @NotNull(message = "Consent method is required")
            @Pattern(regexp = "SELF|WITNESSED", message = "Consent method must be SELF or WITNESSED")
            String method,
            Long witnessUserId) {
    }
}
