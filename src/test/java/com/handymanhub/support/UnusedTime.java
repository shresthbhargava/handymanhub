package com.handymanhub.support;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Start times far past any other test's rows, one stretch of 100 days per call,
 * so that a test counting what happened in a time window sees only its own rows
 * in the shared database. Set the MutableClock to one before creating the rows.
 */
public final class UnusedTime {

    private static final Instant FIRST = Instant.parse("2100-01-01T00:00:00Z");
    private static final AtomicLong NEXT = new AtomicLong();

    private UnusedTime() {}

    public static Instant start() {
        return FIRST.plus(Duration.ofDays(100 * NEXT.getAndIncrement()));
    }
}
