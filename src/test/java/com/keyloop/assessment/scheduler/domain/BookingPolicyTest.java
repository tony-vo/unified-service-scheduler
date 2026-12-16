package com.keyloop.assessment.scheduler.domain;

import static com.keyloop.assessment.scheduler.domain.OpeningHoursTest.weekdays;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.keyloop.assessment.scheduler.domain.OpeningHours.DailyHours;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BookingPolicyTest {

    /** Monday 11 January 2027, 09:00 in London. */
    private static final Instant NOW = Instant.parse("2027-01-11T09:00:00Z");
    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 12);
    private static final Duration ONE_HOUR = Duration.ofHours(1);

    private final OpeningHours london = weekdays(ZoneId.of("Europe/London"), "08:00", "18:00");
    private final BookingPolicy policy = new BookingPolicy(Duration.ofMinutes(15), Duration.ofDays(90));

    @Test
    void granularityMustBeWholeMinutesThatDivideADay() {
        assertThatIllegalArgumentException().isThrownBy(() -> new BookingPolicy(Duration.ofMinutes(7), Duration.ofDays(90)));
        assertThatIllegalArgumentException().isThrownBy(() -> new BookingPolicy(Duration.ofSeconds(90), Duration.ofDays(90)));
        assertThatIllegalArgumentException().isThrownBy(() -> new BookingPolicy(Duration.ZERO, Duration.ofDays(90)));
        assertThatIllegalArgumentException().isThrownBy(() -> new BookingPolicy(Duration.ofMinutes(15), Duration.ZERO));
    }

    @Nested
    class Validate {

        @Test
        void acceptsAnAlignedFutureSlotInsideOpeningHours() {
            assertThatCode(() -> validate("2027-01-12T10:00:00Z", ONE_HOUR)).doesNotThrowAnyException();
            assertThatCode(() -> validate("2027-01-12T17:00:00Z", ONE_HOUR)).doesNotThrowAnyException();
        }

        @ParameterizedTest
        @ValueSource(strings = {"2027-01-11T09:00:00Z", "2027-01-11T08:00:00Z", "2026-12-01T10:00:00Z"})
        void rejectsAStartThatIsNotInTheFuture(String start) {
            assertRefused(start, ONE_HOUR, ErrorCode.START_TIME_IN_PAST);
        }

        @Test
        void rejectsAStartBeyondTheHorizon() {
            BookingPolicy oneDayAhead = new BookingPolicy(Duration.ofMinutes(15), Duration.ofDays(1));

            assertThatCode(() -> oneDayAhead.validate(slot("2027-01-12T09:00:00Z", ONE_HOUR), london, NOW))
                    .doesNotThrowAnyException();
            assertRefusedWith(() -> oneDayAhead.validate(slot("2027-01-12T09:15:00Z", ONE_HOUR), london, NOW),
                    ErrorCode.BEYOND_BOOKING_HORIZON);
        }

        @ParameterizedTest
        @ValueSource(strings = {"2027-01-12T10:05:00Z", "2027-01-12T10:00:30Z", "2027-01-12T10:00:00.001Z"})
        void rejectsAStartOffTheGrid(String start) {
            assertRefused(start, ONE_HOUR, ErrorCode.START_TIME_NOT_ALIGNED);
        }

        @Test
        void alignsTheGridToLocalTime() {
            // Kathmandu is UTC+05:45, so local half hours are not UTC half hours.
            OpeningHours kathmandu = everyDay(ZoneId.of("Asia/Kathmandu"), "09:00", "17:00");
            BookingPolicy halfHourly = new BookingPolicy(Duration.ofMinutes(30), Duration.ofDays(90));

            assertThatCode(() -> halfHourly.validate(slot("2027-01-12T04:15:00Z", ONE_HOUR), kathmandu, NOW))
                    .doesNotThrowAnyException(); // 10:00 local
            assertRefusedWith(() -> halfHourly.validate(slot("2027-01-12T04:30:00Z", ONE_HOUR), kathmandu, NOW),
                    ErrorCode.START_TIME_NOT_ALIGNED); // 10:15 local
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "2027-01-12T07:45:00Z", // starts before opening
                "2027-01-12T17:15:00Z", // finishes after closing
                "2027-01-16T10:00:00Z"  // Saturday: closed
        })
        void rejectsASlotOutsideOpeningHours(String start) {
            assertRefused(start, ONE_HOUR, ErrorCode.OUTSIDE_OPENING_HOURS);
        }

        @Test
        void reportsTheFirstRuleBroken() {
            assertRefused("2027-01-11T08:05:00Z", ONE_HOUR, ErrorCode.START_TIME_IN_PAST);
        }

        private void validate(String start, Duration duration) {
            policy.validate(slot(start, duration), london, NOW);
        }

        private void assertRefused(String start, Duration duration, ErrorCode expected) {
            assertRefusedWith(() -> validate(start, duration), expected);
        }
    }

    @Nested
    class CandidateSlots {

        @Test
        void coversTheDayOnTheGridAndEveryJobFinishesByClosingTime() {
            List<TimeSlot> slots = policy.candidateSlots(TUESDAY, london, ONE_HOUR, NOW);

            assertThat(slots).hasSize(37); // 08:00, 08:15, ... 17:00
            assertThat(slots.get(0)).isEqualTo(slot("2027-01-12T08:00:00Z", ONE_HOUR));
            assertThat(slots.get(slots.size() - 1)).isEqualTo(slot("2027-01-12T17:00:00Z", ONE_HOUR));
        }

        @Test
        void todayStartsAfterNow() {
            List<TimeSlot> slots = policy.candidateSlots(LocalDate.of(2027, 1, 11), london, ONE_HOUR, NOW);

            assertThat(slots.get(0).start()).isEqualTo(Instant.parse("2027-01-11T09:15:00Z"));
            assertThat(slots).hasSize(32);
        }

        @Test
        void aClosedDayHasNone() {
            assertThat(policy.candidateSlots(LocalDate.of(2027, 1, 17), london, ONE_HOUR, NOW)).isEmpty();
        }

        @Test
        void aJobLongerThanTheOpeningWindowHasNone() {
            assertThat(policy.candidateSlots(TUESDAY, london, Duration.ofHours(11), NOW)).isEmpty();
        }

        @Test
        void anOffGridOpeningTimeStartsAtTheNextGridPoint() {
            OpeningHours opensOffGrid = weekdays(ZoneId.of("Europe/London"), "08:10", "12:00");

            assertThat(policy.candidateSlots(TUESDAY, opensOffGrid, ONE_HOUR, NOW).get(0).start())
                    .isEqualTo(Instant.parse("2027-01-12T08:15:00Z"));
        }

        @Test
        void stopsAtTheHorizon() {
            BookingPolicy oneDayAhead = new BookingPolicy(Duration.ofMinutes(15), Duration.ofDays(1));

            assertThat(oneDayAhead.candidateSlots(TUESDAY, london, ONE_HOUR, NOW))
                    .extracting(TimeSlot::start)
                    .containsExactly(
                            Instant.parse("2027-01-12T08:00:00Z"), Instant.parse("2027-01-12T08:15:00Z"),
                            Instant.parse("2027-01-12T08:30:00Z"), Instant.parse("2027-01-12T08:45:00Z"),
                            Instant.parse("2027-01-12T09:00:00Z"));
        }

        @Test
        void everyCandidatePassesValidation() {
            for (TimeSlot candidate : policy.candidateSlots(TUESDAY, london, Duration.ofMinutes(45), NOW)) {
                assertThatCode(() -> policy.validate(candidate, london, NOW)).doesNotThrowAnyException();
            }
        }
    }

    private static void assertRefusedWith(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(SchedulingException.class,
                refused -> assertThat(refused.code()).isEqualTo(expected));
    }

    private static TimeSlot slot(String start, Duration duration) {
        return TimeSlot.starting(Instant.parse(start), duration);
    }

    private static OpeningHours everyDay(ZoneId zone, String opensAt, String closesAt) {
        Map<DayOfWeek, DailyHours> week = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            week.put(day, new DailyHours(LocalTime.parse(opensAt), LocalTime.parse(closesAt)));
        }
        return new OpeningHours(zone, week);
    }
}
