package com.handymanhub.identity;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.UnusedTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ConsentRegistry.withdrawalsBetween, for the weekly operations report. */
class ConsentWithdrawalsBetweenIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired MutableClock clock;
    @Autowired ConsentRegistry consents;

    @Test
    void withdrawalsBetweenCountsConsentsWithdrawnInTheWindow() {
        Instant start = UnusedTime.start();
        clock.set(start);
        Instant from = start.plus(Duration.ofDays(1));
        Instant to = start.plus(Duration.ofDays(8));
        Long before = fixtures.worker(null).userId();
        Long atFrom = fixtures.worker(null).userId();
        Long beforeTo = fixtures.worker(null).userId();
        Long atTo = fixtures.worker(null).userId();
        fixtures.worker(null); // never withdraws

        withdrawAt(before, from.minus(1, ChronoUnit.MICROS));
        withdrawAt(atFrom, from);
        withdrawAt(beforeTo, to.minus(1, ChronoUnit.MICROS));
        withdrawAt(atTo, to);

        assertEquals(2, consents.withdrawalsBetween(from, to));
    }

    private void withdrawAt(Long workerUserId, Instant at) {
        clock.set(at);
        consents.withdraw(workerUserId);
    }
}
