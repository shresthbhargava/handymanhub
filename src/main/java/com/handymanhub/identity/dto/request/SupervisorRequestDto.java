package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotNull;

public record SupervisorRequestDto(
        @NotNull(message = "Mentor profile is required")
        Long mentorProfileId) {
}
