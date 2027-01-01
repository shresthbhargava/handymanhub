package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotBlank;

/** A worker agreeing on their own phone: the method is always SELF. */
public record AgreeRequestDto(
        @NotBlank(message = "Consent version is required")
        String version,
        @NotBlank(message = "Consent language is required")
        String language) {
}
