package com.handymanhub.marketplace.dto.response;

import java.time.Instant;

/** One of the customer's own saved addresses. */
public record AddressResponseDto(Long id, String label, String addressText, String pincode,
                                 Instant createdAt, Instant updatedAt) {}
