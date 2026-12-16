package com.keyloop.assessment.scheduler.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkshopScheduleTest {

    private static final String OIL = "GENERAL_SERVICE";
    private static final String EV = "EV_HIGH_VOLTAGE";

    private final ServiceBay bay1 = new ServiceBay(UUID.randomUUID(), "Bay 1");
    private final ServiceBay bay2 = new ServiceBay(UUID.randomUUID(), "Bay 2");
    private final Technician ava = new Technician(UUID.randomUUID(), "Ava", Set.of(OIL));
    private final Technician ben = new Technician(UUID.randomUUID(), "Ben", Set.of(OIL));
    private final Technician chloe = new Technician(UUID.randomUUID(), "Chloe", Set.of(OIL, EV));

    private final List<Booking> bookings = new ArrayList<>();

    @Test
    void aSlotIsBookableWhenABayAndAQualifiedTechnicianAreBothFree() {
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava));

        Availability availability = schedule.availabilityFor(slot("10:00", "11:00"), OIL);

        assertThat(availability.isBookable()).isTrue();
        assertThat(availability.missingResources()).isEmpty();
        assertThat(schedule.allocate(slot("10:00", "11:00"), OIL)).contains(new Allocation(bay1, ava));
    }

    @Test
    void onlyTechniciansWithTheRequiredSkillCount() {
        WorkshopSchedule schedule = schedule(List.of(bay1, bay2), List.of(ava, ben));

        Availability availability = schedule.availabilityFor(slot("10:00", "12:00"), EV);

        assertThat(availability.isBookable()).isFalse();
        assertThat(availability.missingResources()).containsExactly(MissingResource.QUALIFIED_TECHNICIAN);
        assertThat(schedule.allocate(slot("10:00", "12:00"), EV)).isEmpty();
        assertThat(schedule.offers(EV)).isFalse();
    }

    @Test
    void theQualifiedTechnicianIsAllocatedEvenWhenOthersAreFree() {
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava, ben, chloe));

        assertThat(schedule.allocate(slot("10:00", "12:00"), EV)).contains(new Allocation(bay1, chloe));
    }

    @Test
    void aBusyBayIsMissingEvenWhenATechnicianIsFree() {
        booked(bay1, ava, "10:00", "11:00");
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava, ben));

        Availability availability = schedule.availabilityFor(slot("10:00", "11:00"), OIL);

        assertThat(availability.freeTechnicians()).containsExactly(ben);
        assertThat(availability.missingResources()).containsExactly(MissingResource.SERVICE_BAY);
    }

    @Test
    void aBusyTechnicianIsMissingEvenWhenABayIsFree() {
        booked(bay1, ava, "10:00", "11:00");
        WorkshopSchedule schedule = schedule(List.of(bay1, bay2), List.of(ava));

        Availability availability = schedule.availabilityFor(slot("10:00", "11:00"), OIL);

        assertThat(availability.freeBays()).containsExactly(bay2);
        assertThat(availability.missingResources()).containsExactly(MissingResource.QUALIFIED_TECHNICIAN);
    }

    @Test
    void bothCanBeMissing() {
        booked(bay1, ava, "10:00", "11:00");
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava));

        assertThat(schedule.availabilityFor(slot("10:00", "11:00"), OIL).missingResources())
                .containsExactly(MissingResource.SERVICE_BAY, MissingResource.QUALIFIED_TECHNICIAN);
    }

    @Test
    void aResourceMustBeFreeForTheWholeJobNotJustAtTheStart() {
        booked(bay1, ava, "11:30", "12:30");
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava));

        assertThat(schedule.availabilityFor(slot("10:00", "11:00"), OIL).isBookable()).isTrue();
        assertThat(schedule.availabilityFor(slot("10:45", "11:45"), OIL).isBookable()).isFalse();
        assertThat(schedule.availabilityFor(slot("12:15", "13:15"), OIL).isBookable()).isFalse();
    }

    @Test
    void backToBackJobsCanShareABayAndATechnician() {
        booked(bay1, ava, "10:00", "11:00");
        WorkshopSchedule schedule = schedule(List.of(bay1), List.of(ava));

        assertThat(schedule.allocate(slot("11:00", "12:00"), OIL)).contains(new Allocation(bay1, ava));
        assertThat(schedule.allocate(slot("09:00", "10:00"), OIL)).contains(new Allocation(bay1, ava));
    }

    @Test
    void theTechnicianWithTheFewestBookedMinutesGetsTheJob() {
        // Ava would win a tie on name, so only the lighter load can make Ben the choice.
        booked(bay1, ava, "08:00", "10:00");
        booked(bay2, ben, "08:00", "09:00");
        WorkshopSchedule schedule = schedule(List.of(bay1, bay2), List.of(ava, ben));

        assertThat(schedule.allocate(slot("13:00", "14:00"), OIL).orElseThrow().technician()).isEqualTo(ben);
    }

    @Test
    void tiesBreakByNameSoTheChoiceIsDeterministic() {
        WorkshopSchedule schedule = schedule(List.of(bay2, bay1), List.of(ben, ava));

        assertThat(schedule.allocate(slot("10:00", "11:00"), OIL)).contains(new Allocation(bay1, ava));
    }

    @Test
    void aDealershipWithNoBaysOffersNothing() {
        assertThat(schedule(List.of(), List.of(ava)).offers(OIL)).isFalse();
        assertThat(schedule(List.of(bay1), List.of(ava)).offers(OIL)).isTrue();
    }

    private WorkshopSchedule schedule(List<ServiceBay> bays, List<Technician> technicians) {
        return new WorkshopSchedule(bays, technicians, bookings);
    }

    private void booked(ServiceBay bay, Technician technician, String start, String end) {
        bookings.add(new Booking(bay.id(), technician.id(), slot(start, end)));
    }

    private static TimeSlot slot(String start, String end) {
        return new TimeSlot(Instant.parse("2027-01-12T" + start + ":00Z"), Instant.parse("2027-01-12T" + end + ":00Z"));
    }
}
