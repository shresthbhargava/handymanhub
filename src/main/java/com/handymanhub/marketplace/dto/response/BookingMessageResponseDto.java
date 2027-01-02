package com.handymanhub.marketplace.dto.response;

import com.handymanhub.marketplace.model.BookingMessage;

import java.time.Instant;

/**
 * One note on a booking. from is the side that wrote it; mine says whether the
 * caller did. No user id, name, phone or email of either side.
 */
public record BookingMessageResponseDto(Long id, BookingMessage.Side from, boolean mine, String body,
                                        Instant createdAt) {}
