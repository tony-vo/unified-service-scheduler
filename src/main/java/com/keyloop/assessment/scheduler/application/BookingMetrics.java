package com.keyloop.assessment.scheduler.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Business metrics for bookings, exported to Prometheus as {@code scheduler_bookings_total},
 * {@code scheduler_booking_duration_seconds} (a histogram, so p50, p95 and p99 can be computed across replicas)
 * and {@code scheduler_booking_conflict_retries_total}. Tags are low-cardinality: outcome and error code only.
 */
@Component
public class BookingMetrics {

    private final MeterRegistry registry;
    private final Counter conflictRetries;

    public BookingMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.conflictRetries = Counter.builder("scheduler.booking.conflict.retries")
                .description("Booking attempts retried because a concurrent booking took the bay, technician or vehicle first")
                .register(registry);
    }

    public Timer.Sample startTimer() {
        return Timer.start(registry);
    }

    /**
     * @param outcome confirmed, replayed, unavailable, rejected or error
     * @param reason  the error code when the booking was refused, otherwise "none"
     */
    public void recordBooking(Timer.Sample sample, String outcome, String reason) {
        sample.stop(Timer.builder("scheduler.booking.duration")
                .description("Time taken to handle a booking request")
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(registry));
        Counter.builder("scheduler.bookings")
                .description("Booking requests by outcome; reason is the error code when a booking was refused")
                .tag("outcome", outcome)
                .tag("reason", reason)
                .register(registry)
                .increment();
    }

    public void conflictRetry() {
        conflictRetries.increment();
    }
}
