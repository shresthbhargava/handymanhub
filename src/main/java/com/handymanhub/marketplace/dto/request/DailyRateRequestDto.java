package com.handymanhub.marketplace.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

/**
 * A worker's daily rate in rupees, set by an admin: ₹100 to ₹20,000, in paise at
 * most. Null clears it: the worker is then shown with "Rate not set".
 */
public record DailyRateRequestDto(
        @DecimalMin(value = MIN, message = "Daily rate must be at least 100")
        @DecimalMax(value = MAX, message = "Daily rate must be at most 20000")
        @Digits(integer = 5, fraction = 2, message = "Invalid daily rate format")
        BigDecimal dailyRate) {

    public static final String MIN = "100";
    public static final String MAX = "20000";
}
