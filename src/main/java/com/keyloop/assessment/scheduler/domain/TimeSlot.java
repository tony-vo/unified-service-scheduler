package com.keyloop.assessment.scheduler.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A half-open time interval {@code [start, end)}.
 *
 * <p>Half-open means a job that ends at 11:00 does not overlap one that starts at 11:00, so back-to-back
 * bookings can share a bay or a technician. PostgreSQL's {@code tstzrange(start, end, '[)')} uses the same
 * convention, which keeps the application check and the database constraint in agreement.
 */
public record TimeSlot(Instant start, Instant end) {

    public TimeSlot {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("A time slot must end after it starts: " + start + " to " + end);
        }
    }

    public static TimeSlot starting(Instant start, Duration duration) {
        return new TimeSlot(start, start.plus(duration));
    }

    public boolean overlaps(TimeSlot other) {
        return start.isBefore(other.end) && other.start.isBefore(end);
    }

    public boolean contains(TimeSlot other) {
        return !other.start.isBefore(start) && !other.end.isAfter(end);
    }

    public Duration duration() {
        return Duration.between(start, end);
    }
}
