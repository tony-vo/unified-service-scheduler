package com.keyloop.assessment.testsupport;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

    /** Monday 11 January 2027, 09:00 UTC (also 09:00 in London). Most tests book for the Tuesday after. */
    public static final Instant NOW = Instant.parse("2027-01-11T09:00:00Z");

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock(NOW);
    }
}
