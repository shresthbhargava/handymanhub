package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** A consent staff record for a worker. method is a String so a bad value is a 400. */
public record WorkerConsentRequestDto(
        @NotBlank(message = "Consent version is required")
        String version,
        @NotBlank(message = "Consent language is required")
        String language,
        @NotNull(message = "Consent method is required")
        @Pattern(regexp = "SELF|WITNESSED", message = "Consent method must be SELF or WITNESSED")
        String method,
        Long witnessUserId) {
}
