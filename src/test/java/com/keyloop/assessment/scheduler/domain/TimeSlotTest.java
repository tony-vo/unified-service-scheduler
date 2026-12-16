package com.keyloop.assessment.scheduler.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TimeSlotTest {

    private static final TimeSlot TEN_TO_ELEVEN = slot("10:00", "11:00");

    @Test
    void endMustBeAfterStart() {
        Instant ten = at("10:00");
        assertThatIllegalArgumentException().isThrownBy(() -> new TimeSlot(ten, ten));
        assertThatIllegalArgumentException().isThrownBy(() -> new TimeSlot(ten, at("09:00")));
    }

    @Test
    void startingAddsTheDuration() {
        TimeSlot slot = TimeSlot.starting(at("10:00"), Duration.ofMinutes(45));

        assertThat(slot.end()).isEqualTo(at("10:45"));
        assertThat(slot.duration()).isEqualTo(Duration.ofMinutes(45));
    }

    @ParameterizedTest(name = "[10:00, 11:00) and [{0}, {1}) overlap: {2}")
    @CsvSource({
            "10:00, 11:00, true",   // identical
            "10:30, 11:30, true",   // starts inside
            "09:30, 10:30, true",   // ends inside
            "10:15, 10:45, true",   // inside
            "09:00, 12:00, true",   // around
            "11:00, 12:00, false",  // back-to-back after: half-open, so 11:00 is free
            "09:00, 10:00, false",  // back-to-back before
            "12:00, 13:00, false"   // apart
    })
    void overlapsUsesHalfOpenIntervals(String start, String end, boolean expected) {
        TimeSlot other = slot(start, end);

        assertThat(TEN_TO_ELEVEN.overlaps(other)).isEqualTo(expected);
        assertThat(other.overlaps(TEN_TO_ELEVEN)).isEqualTo(expected);
    }

    @Test
    void containsIncludesBothEnds() {
        assertThat(TEN_TO_ELEVEN.contains(slot("10:00", "11:00"))).isTrue();
        assertThat(TEN_TO_ELEVEN.contains(slot("10:15", "10:45"))).isTrue();
        assertThat(TEN_TO_ELEVEN.contains(slot("10:30", "11:15"))).isFalse();
        assertThat(TEN_TO_ELEVEN.contains(slot("09:45", "10:30"))).isFalse();
    }

    private static TimeSlot slot(String start, String end) {
        return new TimeSlot(at(start), at(end));
    }

    private static Instant at(String time) {
        return Instant.parse("2027-01-12T" + time + ":00Z");
    }
}
