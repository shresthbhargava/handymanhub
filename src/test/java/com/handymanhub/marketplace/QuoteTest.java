package com.handymanhub.marketplace;

import com.handymanhub.marketplace.service.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class QuoteTest {

    private static BigDecimal rupees(String value) {
        return new BigDecimal(value);
    }

    @Test
    void theTotalIsTheRateTimesTheDaysInRupeesAndPaise() {
        Quote quote = Quote.of(rupees("700"), 3);
        assertEquals(rupees("700.00"), quote.dailyRate());
        assertEquals(rupees("2100.00"), quote.total());
    }

    // Half a paisa rounds up, and the total is the rounded rate times the days:
    // what the customer was shown, not 333.335 × 3 = 1000.005.
    @Test
    void theRateIsRoundedToThePaisaBeforeTheDaysMultiplyIt() {
        Quote quote = Quote.of(rupees("333.335"), 3);
        assertEquals(rupees("333.34"), quote.dailyRate());
        assertEquals(rupees("1000.02"), quote.total());

        assertEquals(rupees("333.33"), Quote.of(rupees("333.334"), 1).total());
        assertEquals(rupees("0.01"), Quote.of(rupees("0.005"), 1).dailyRate());
        assertEquals(rupees("7300000.00"), Quote.of(rupees("20000"), 365).total());
    }

    @Test
    void noRateMeansNoQuote() {
        assertEquals(Quote.NONE, Quote.of(null, 4));
        assertNull(Quote.NONE.dailyRate());
        assertNull(Quote.NONE.total());
    }

    @Test
    void aBookingIsAtLeastOneDay() {
        assertThrows(IllegalArgumentException.class, () -> Quote.of(rupees("500"), 0));
    }
}
