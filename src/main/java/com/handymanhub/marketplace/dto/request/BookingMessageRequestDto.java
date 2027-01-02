package com.handymanhub.marketplace.dto.request;

import jakarta.validation.constraints.NotNull;

/** A note to the other side of a booking: 1 to 500 characters once trimmed (checked by the service). */
public record BookingMessageRequestDto(@NotNull(message = "Message is required") String body) {}
