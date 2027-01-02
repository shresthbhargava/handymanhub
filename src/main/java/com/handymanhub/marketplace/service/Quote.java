package com.handymanhub.marketplace.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The price a booking is quoted at: the worker's daily rate, in whole paise,
 * times the days. Computed on the server only, never taken from a request.
 * Paid in cash to the worker; HunarSetu takes no payment.
 */
public record Quote(BigDecimal dailyRate, BigDecimal total) {

    /** No rate set: the booking goes ahead with no estimate. */
    public static final Quote NONE = new Quote(null, null);

    public static Quote of(BigDecimal dailyRate, int days) {
        if (dailyRate == null) {
            return NONE;
        }
        if (days < 1) {
            throw new IllegalArgumentException("A booking is at least 1 day");
        }
        // The rate is rounded first, so that the total is exactly the rate shown times the days.
        BigDecimal rate = dailyRate.setScale(2, RoundingMode.HALF_UP);
        return new Quote(rate, rate.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP));
    }
}
