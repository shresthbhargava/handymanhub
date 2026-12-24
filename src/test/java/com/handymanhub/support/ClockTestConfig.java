package com.handymanhub.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@TestConfiguration(proxyBeanMethods = false)
public class ClockTestConfig {

    @Bean
    @Primary
    MutableClock mutableClock() {
        // Microseconds, the precision of the DATETIME(6) columns.
        return new MutableClock(Instant.now().truncatedTo(ChronoUnit.MICROS));
    }
}
