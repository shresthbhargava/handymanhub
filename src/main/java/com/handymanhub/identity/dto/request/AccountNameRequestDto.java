package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotNull;

/** A customer's new name: 2 to 100 characters once trimmed (checked by the service). */
public record AccountNameRequestDto(@NotNull(message = "Name is required") String name) {}
