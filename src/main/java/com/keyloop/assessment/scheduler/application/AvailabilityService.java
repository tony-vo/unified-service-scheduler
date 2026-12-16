package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.config.SchedulingProperties;
import com.keyloop.assessment.scheduler.domain.Availability;
import com.keyloop.assessment.scheduler.domain.BookingPolicy;
import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.OpeningHours;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.scheduler.domain.ServiceType;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import com.keyloop.assessment.scheduler.domain.WorkshopSchedule;
import com.keyloop.assessment.scheduler.persistence.AppointmentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds free start times. The answer is a snapshot with no hold on the slot: booking repeats every check, and the
 * database has the final word.
 */
@Service
@Transactional(readOnly = true)
public class AvailabilityService {

    private final ReferenceDataService referenceData;
    private final WorkshopScheduleLoader scheduleLoader;
    private final AppointmentRepository appointments;
    private final BookingPolicy policy;
    private final SchedulingProperties properties;
    private final Clock clock;

    public AvailabilityService(ReferenceDataService referenceData, WorkshopScheduleLoader scheduleLoader,
                               AppointmentRepository appointments, BookingPolicy policy,
                               SchedulingProperties properties, Clock clock) {
        this.referenceData = referenceData;
        this.scheduleLoader = scheduleLoader;
        this.appointments = appointments;
        this.policy = policy;
        this.properties = properties;
        this.clock = clock;
    }

    /** Start times on a local date when a bay and a qualified technician are both free for the whole job. */
    public DayAvailability availableSlots(UUID dealershipId, String serviceTypeCode, LocalDate date) {
        Dealership dealership = referenceData.dealership(dealershipId);
        ServiceType serviceType = referenceData.serviceType(serviceTypeCode);
        OpeningHours openingHours = dealership.openingHours();
        List<TimeSlot> candidates = policy.candidateSlots(date, openingHours, serviceType.duration(), clock.instant());
        if (candidates.isEmpty()) {
            // Closed, already past or beyond the booking horizon: nothing to look up, however far away the date is.
            return new DayAvailability(dealership, serviceType, date, List.of());
        }
        WorkshopSchedule schedule = scheduleLoader.load(dealershipId, openingHours.calendarDay(date));
        requireOffered(schedule, dealership, serviceType);

        List<Availability> slots = candidates.stream()
                .map(slot -> schedule.availabilityFor(slot, serviceType.requiredSkill()))
                .filter(Availability::isBookable)
                .toList();
        return new DayAvailability(dealership, serviceType, date, slots);
    }

    /**
     * The next free start times after {@code after}, searched day by day over the configured window. Used to
     * offer alternatives when a requested slot is taken, so it also skips times when the vehicle is booked
     * elsewhere: an alternative the vehicle cannot take would only be refused with VEHICLE_ALREADY_BOOKED. Loads
     * the whole window in one pass.
     */
    public List<TimeSlot> nextFreeSlots(Dealership dealership, ServiceType serviceType, UUID vehicleId,
                                        Instant after, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        OpeningHours openingHours = dealership.openingHours();
        LocalDate firstDay = openingHours.localDateOf(after);
        LocalDate lastDay = firstDay.plusDays(properties.alternativesSearchDays() - 1L);
        TimeSlot window = new TimeSlot(openingHours.calendarDay(firstDay).start(), openingHours.calendarDay(lastDay).end());
        WorkshopSchedule schedule = scheduleLoader.load(dealership.id(), window);
        List<TimeSlot> vehicleBooked = appointments
                .findConfirmedOverlappingForVehicle(vehicleId, window.start(), window.end()).stream()
                .map(appointment -> new TimeSlot(appointment.getStartTime(), appointment.getEndTime()))
                .toList();
        Instant now = clock.instant();

        List<TimeSlot> alternatives = new ArrayList<>();
        for (LocalDate date = firstDay; !date.isAfter(lastDay); date = date.plusDays(1)) {
            for (TimeSlot slot : policy.candidateSlots(date, openingHours, serviceType.duration(), now)) {
                if (slot.start().isAfter(after)
                        && vehicleBooked.stream().noneMatch(slot::overlaps)
                        && schedule.availabilityFor(slot, serviceType.requiredSkill()).isBookable()) {
                    alternatives.add(slot);
                    if (alternatives.size() == limit) {
                        return alternatives;
                    }
                }
            }
        }
        return alternatives;
    }

    static void requireOffered(WorkshopSchedule schedule, Dealership dealership, ServiceType serviceType) {
        if (!schedule.offers(serviceType.requiredSkill())) {
            throw new SchedulingException(ErrorCode.SERVICE_NOT_OFFERED,
                    dealership.name() + " has no active service bay or no technician qualified for "
                            + serviceType.name() + " (" + serviceType.requiredSkill() + ").");
        }
    }
}
