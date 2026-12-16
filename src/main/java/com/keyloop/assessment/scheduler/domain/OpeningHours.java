package com.keyloop.assessment.scheduler.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A dealership's weekly opening hours in its own time zone (assumption A1). A day with no entry is closed.
 */
public final class OpeningHours {

    /** Opening and closing time on one day of the week, in the dealership's local time. */
    public record DailyHours(LocalTime opensAt, LocalTime closesAt) {

        public DailyHours {
            Objects.requireNonNull(opensAt, "opensAt");
            Objects.requireNonNull(closesAt, "closesAt");
            if (!closesAt.isAfter(opensAt)) {
                throw new IllegalArgumentException("Closing time must be after opening time: " + opensAt + " to " + closesAt);
            }
        }
    }

    private final ZoneId zone;
    private final Map<DayOfWeek, DailyHours> weeklyHours;

    public OpeningHours(ZoneId zone, Map<DayOfWeek, DailyHours> weeklyHours) {
        this.zone = Objects.requireNonNull(zone, "zone");
        EnumMap<DayOfWeek, DailyHours> copy = new EnumMap<>(DayOfWeek.class);
        copy.putAll(weeklyHours);
        this.weeklyHours = Collections.unmodifiableMap(copy);
    }

    public ZoneId zone() {
        return zone;
    }

    public Map<DayOfWeek, DailyHours> weeklyHours() {
        return weeklyHours;
    }

    /** The opening window on a local date, or empty when the dealership is closed that day. */
    public Optional<TimeSlot> windowOn(LocalDate date) {
        DailyHours hours = weeklyHours.get(date.getDayOfWeek());
        if (hours == null) {
            return Optional.empty();
        }
        return Optional.of(new TimeSlot(
                date.atTime(hours.opensAt()).atZone(zone).toInstant(),
                date.atTime(hours.closesAt()).atZone(zone).toInstant()));
    }

    /** True when the slot starts and finishes inside the opening window of the day it starts on. */
    public boolean accommodates(TimeSlot slot) {
        return windowOn(localDateOf(slot.start()))
                .map(window -> window.contains(slot))
                .orElse(false);
    }

    public LocalDate localDateOf(Instant instant) {
        return instant.atZone(zone).toLocalDate();
    }

    /** Local midnight to the next local midnight, as instants. */
    public TimeSlot calendarDay(LocalDate date) {
        return new TimeSlot(date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant());
    }
}
