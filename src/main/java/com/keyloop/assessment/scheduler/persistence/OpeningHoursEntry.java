package com.keyloop.assessment.scheduler.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.LocalTime;
import java.util.Objects;

/** One row of {@code opening_hours}: the hours of one day of the week (ISO numbering, 1 = Monday). */
@Embeddable
public class OpeningHoursEntry {

    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @Column(name = "opens_at", nullable = false)
    private LocalTime opensAt;

    @Column(name = "closes_at", nullable = false)
    private LocalTime closesAt;

    protected OpeningHoursEntry() {
    }

    public int getDayOfWeek() {
        return dayOfWeek;
    }

    public LocalTime getOpensAt() {
        return opensAt;
    }

    public LocalTime getClosesAt() {
        return closesAt;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof OpeningHoursEntry that
                && dayOfWeek == that.dayOfWeek
                && Objects.equals(opensAt, that.opensAt)
                && Objects.equals(closesAt, that.closesAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dayOfWeek, opensAt, closesAt);
    }
}
