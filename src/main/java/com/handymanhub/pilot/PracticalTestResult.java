package com.handymanhub.pilot;

import java.time.Instant;

/**
 * An independent assessor's score, 0 to 100, when the test was held, and the
 * version of the practical-test list it was recorded under: the tested row's
 * own list, not the trade's current one. listVersion is null only for a test
 * recorded before the lists existed (V28).
 */
public record PracticalTestResult(int score, Instant conductedAt, Integer listVersion) {}
