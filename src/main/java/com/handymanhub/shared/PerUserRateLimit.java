package com.handymanhub.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * At most {@code max} tries in a sliding {@code window}, per user, in memory
 * (one instance, as RateLimitFilter). Each call to {@link #allow} counts as a
 * try, whether or not what follows succeeds.
 */
public class PerUserRateLimit {

    private final Clock clock;
    private final int max;
    private final Duration window;
    private final String what;
    private final Map<Long, Deque<Instant>> recent = new ConcurrentHashMap<>();

    /** {@code what} names the action in the 429's message, e.g. "password changes". */
    public PerUserRateLimit(Clock clock, int max, Duration window, String what) {
        this.clock = clock;
        this.max = max;
        this.window = window;
        this.what = what;
    }

    /** Counts a try, or throws a 429 with the seconds until the oldest one leaves the window. */
    public void allow(Long userId) {
        Instant now = clock.instant();
        Instant oldest = now.minus(window);
        long[] retryAfter = {0};
        recent.compute(userId, (id, tries) -> {
            Deque<Instant> kept = tries == null ? new ArrayDeque<>() : tries;
            while (!kept.isEmpty() && !kept.peekFirst().isAfter(oldest)) {
                kept.pollFirst();
            }
            if (kept.size() >= max) {
                retryAfter[0] = Math.max(1, Duration.between(now, kept.peekFirst().plus(window)).toSeconds());
            } else {
                kept.addLast(now);
            }
            return kept;
        });
        if (retryAfter[0] > 0) {
            throw new TooManyRequestsException("Too many " + what + ". Try again in " + retryAfter[0] + " seconds.",
                    retryAfter[0]);
        }
    }
}
