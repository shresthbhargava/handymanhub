package com.handymanhub.pilot;

import java.time.Instant;

/** An independent assessor's score, 0 to 100, and when the test was held. */
public record PracticalTestResult(int score, Instant conductedAt) {}
