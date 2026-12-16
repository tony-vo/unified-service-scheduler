package com.keyloop.assessment.scheduler.config;

import com.keyloop.assessment.scheduler.domain.BookingPolicy;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SchedulingProperties.class)
public class SchedulingConfig {

    /** Injected rather than called statically, so tests can pin "now". */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    BookingPolicy bookingPolicy(SchedulingProperties properties) {
        return new BookingPolicy(Duration.ofMinutes(properties.slotMinutes()), Duration.ofDays(properties.bookingHorizonDays()));
    }
}
