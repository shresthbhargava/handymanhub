package com.handymanhub.marketplace.dto.response;

import com.handymanhub.marketplace.model.Booking;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One of a worker's own bookings, as the worker's phone keeps it: only what the
 * screen shows. address and notes are null once the job is completed or cancelled.
 * The quote is the rate and total fixed when the booking was made (null with no
 * rate then), paid in cash to the worker.
 */
public record MyBookingResponseDto(Long id, String customerName, String skillName, LocalDate scheduledDate,
                                   Integer durationDays, String address, String notes, Booking.Status status,
                                   BigDecimal quotedDailyRate, BigDecimal quotedTotal) {}
