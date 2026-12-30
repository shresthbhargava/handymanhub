package com.handymanhub.marketplace.dto.request;

import com.handymanhub.marketplace.model.Booking;
import jakarta.validation.constraints.NotNull;

/** The status a worker moves their own booking to. */
public record MyBookingStatusRequestDto(@NotNull Booking.Status next) {}
