package com.keyloop.assessment.scheduler.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.keyloop.assessment.scheduler.domain.OpeningHours.DailyHours;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpeningHoursTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");
    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 12);

    @Test
    void closingTimeMustBeAfterOpeningTime() {
        assertThatIllegalArgumentException().isThrownBy(() -> new DailyHours(LocalTime.of(18, 0), LocalTime.of(8, 0)));
        assertThatIllegalArgumentException().isThrownBy(() -> new DailyHours(LocalTime.NOON, LocalTime.NOON));
    }

    @Test
    void aDayWithNoHoursIsClosed() {
        OpeningHours hours = weekdays(LONDON, "08:00", "18:00");

        assertThat(hours.windowOn(LocalDate.of(2027, 1, 16))).isEmpty(); // Saturday
        assertThat(hours.windowOn(TUESDAY)).contains(new TimeSlot(
                Instant.parse("2027-01-12T08:00:00Z"), Instant.parse("2027-01-12T18:00:00Z")));
    }

    @Test
    void hoursAreLocalTimeSoTheUtcWindowMovesWithDaylightSaving() {
        OpeningHours hours = weekdays(LONDON, "08:00", "18:00");

        // British Summer Time starts on Sunday 28 March 2027.
        assertThat(hours.windowOn(LocalDate.of(2027, 3, 26)).orElseThrow().start())
                .isEqualTo(Instant.parse("2027-03-26T08:00:00Z"));
        assertThat(hours.windowOn(LocalDate.of(2027, 3, 29)).orElseThrow().start())
                .isEqualTo(Instant.parse("2027-03-29T07:00:00Z"));
    }

    @Test
    void accommodatesOnlySlotsThatFinishByClosingTime() {
        OpeningHours hours = weekdays(LONDON, "08:00", "18:00");

        assertThat(hours.accommodates(slot("2027-01-12T08:00:00Z", 60))).isTrue();
        assertThat(hours.accommodates(slot("2027-01-12T17:00:00Z", 60))).isTrue();
        assertThat(hours.accommodates(slot("2027-01-12T17:15:00Z", 60))).isFalse();
        assertThat(hours.accommodates(slot("2027-01-12T07:45:00Z", 60))).isFalse();
        assertThat(hours.accommodates(slot("2027-01-16T10:00:00Z", 60))).isFalse(); // Saturday
    }

    @Test
    void usesTheDealershipsZoneNotUtc() {
        OpeningHours berlin = weekdays(ZoneId.of("Europe/Berlin"), "07:30", "17:00");

        // 06:30 UTC is 07:30 in Berlin in January.
        assertThat(berlin.accommodates(slot("2027-01-12T06:30:00Z", 60))).isTrue();
        assertThat(berlin.accommodates(slot("2027-01-12T06:15:00Z", 60))).isFalse();
        assertThat(berlin.localDateOf(Instant.parse("2027-01-12T23:30:00Z"))).isEqualTo(LocalDate.of(2027, 1, 13));
    }

    @Test
    void calendarDayIsShorterWhenTheClocksGoForward() {
        OpeningHours hours = weekdays(LONDON, "08:00", "18:00");

        assertThat(hours.calendarDay(TUESDAY).duration()).isEqualTo(Duration.ofHours(24));
        assertThat(hours.calendarDay(LocalDate.of(2027, 3, 28)).duration()).isEqualTo(Duration.ofHours(23));
    }

    static OpeningHours weekdays(ZoneId zone, String opensAt, String closesAt) {
        Map<DayOfWeek, DailyHours> week = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY) {
                week.put(day, new DailyHours(LocalTime.parse(opensAt), LocalTime.parse(closesAt)));
            }
        }
        return new OpeningHours(zone, week);
    }

    private static TimeSlot slot(String start, int minutes) {
        return TimeSlot.starting(Instant.parse(start), Duration.ofMinutes(minutes));
    }
}
