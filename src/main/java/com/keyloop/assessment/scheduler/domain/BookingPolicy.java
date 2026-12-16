package com.keyloop.assessment.scheduler.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The time rules every booking must meet (assumptions A1 and A6): it starts in the future, no further ahead than
 * the booking horizon, on the slot grid in the dealership's local time, and fits inside one day's opening hours.
 */
public final class BookingPolicy {

    private static final long MINUTES_PER_DAY = Duration.ofDays(1).toMinutes();

    private final Duration slotGranularity;
    private final Duration bookingHorizon;

    public BookingPolicy(Duration slotGranularity, Duration bookingHorizon) {
        Objects.requireNonNull(slotGranularity, "slotGranularity");
        Objects.requireNonNull(bookingHorizon, "bookingHorizon");
        long stepMinutes = slotGranularity.toMinutes();
        if (stepMinutes <= 0 || !slotGranularity.equals(Duration.ofMinutes(stepMinutes)) || MINUTES_PER_DAY % stepMinutes != 0) {
            throw new IllegalArgumentException("Slot granularity must be a whole number of minutes that divides a day: " + slotGranularity);
        }
        if (bookingHorizon.isNegative() || bookingHorizon.isZero()) {
            throw new IllegalArgumentException("Booking horizon must be positive: " + bookingHorizon);
        }
        this.slotGranularity = slotGranularity;
        this.bookingHorizon = bookingHorizon;
    }

    public Duration slotGranularity() {
        return slotGranularity;
    }

    public Duration bookingHorizon() {
        return bookingHorizon;
    }

    /** Throws a {@link SchedulingException} naming the first rule the slot breaks; returns quietly otherwise. */
    public void validate(TimeSlot slot, OpeningHours openingHours, Instant now) {
        if (!slot.start().isAfter(now)) {
            throw new SchedulingException(ErrorCode.START_TIME_IN_PAST,
                    "The start time " + slot.start() + " is not in the future.");
        }
        if (slot.start().isAfter(now.plus(bookingHorizon))) {
            throw new SchedulingException(ErrorCode.BEYOND_BOOKING_HORIZON,
                    "Appointments can be booked at most " + bookingHorizon.toDays() + " days ahead.");
        }
        if (!isOnGrid(slot.start(), openingHours.zone())) {
            throw new SchedulingException(ErrorCode.START_TIME_NOT_ALIGNED,
                    "Start times must fall on a " + slotGranularity.toMinutes()
                            + "-minute boundary in the dealership's local time (" + openingHours.zone() + ").");
        }
        if (!openingHours.accommodates(slot)) {
            throw new SchedulingException(ErrorCode.OUTSIDE_OPENING_HOURS,
                    "The appointment must start and finish within the dealership's opening hours.");
        }
    }

    /** True when the instant sits on the slot grid in local time, with no seconds. */
    public boolean isOnGrid(Instant start, ZoneId zone) {
        LocalTime local = start.atZone(zone).toLocalTime();
        long minuteOfDay = local.getHour() * 60L + local.getMinute();
        return local.getSecond() == 0 && local.getNano() == 0 && minuteOfDay % slotGranularity.toMinutes() == 0;
    }

    /**
     * Every start time on a date that passes the time rules: on the grid, inside the opening window with the
     * whole job finished by closing time, after {@code now} and within the horizon. Whether a bay and a
     * technician are free is decided separately, by {@link WorkshopSchedule}.
     */
    public List<TimeSlot> candidateSlots(LocalDate date, OpeningHours openingHours, Duration jobDuration, Instant now) {
        Optional<TimeSlot> window = openingHours.windowOn(date);
        if (window.isEmpty()) {
            return List.of();
        }
        Instant latestStart = now.plus(bookingHorizon);
        List<TimeSlot> candidates = new ArrayList<>();
        Instant start = firstGridPointAtOrAfter(window.get().start(), openingHours.zone());
        while (!start.plus(jobDuration).isAfter(window.get().end())) {
            if (start.isAfter(now) && !start.isAfter(latestStart)) {
                candidates.add(TimeSlot.starting(start, jobDuration));
            }
            start = start.plus(slotGranularity);
        }
        return candidates;
    }

    private Instant firstGridPointAtOrAfter(Instant instant, ZoneId zone) {
        ZonedDateTime local = instant.atZone(zone).truncatedTo(ChronoUnit.MINUTES);
        if (local.toInstant().isBefore(instant)) {
            local = local.plusMinutes(1);
        }
        long step = slotGranularity.toMinutes();
        long remainder = (local.getHour() * 60L + local.getMinute()) % step;
        return remainder == 0 ? local.toInstant() : local.plusMinutes(step - remainder).toInstant();
    }
}
