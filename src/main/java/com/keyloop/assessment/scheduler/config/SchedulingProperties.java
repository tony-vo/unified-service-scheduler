package com.keyloop.assessment.scheduler.config;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Tunable scheduling rules, bound from {@code scheduler.*}.
 *
 * @param slotMinutes            start-time grid in the dealership's local time (assumption A6)
 * @param bookingHorizonDays     how far ahead a booking may start (A6)
 * @param maxBookingAttempts     attempts before a booking that keeps meeting concurrent writes returns 409 BOOKING_CONTENTION
 * @param alternativesLimit      free start times suggested when a slot is unavailable
 * @param alternativesSearchDays how many days ahead to look for those suggestions
 */
@Validated
@ConfigurationProperties(prefix = "scheduler")
public record SchedulingProperties(
        @DefaultValue("15") @Positive int slotMinutes,
        @DefaultValue("90") @Positive int bookingHorizonDays,
        @DefaultValue("3") @Positive int maxBookingAttempts,
        @DefaultValue("5") @PositiveOrZero int alternativesLimit,
        @DefaultValue("14") @Positive int alternativesSearchDays) {
}
