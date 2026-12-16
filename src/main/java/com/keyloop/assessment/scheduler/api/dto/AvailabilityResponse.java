package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.application.DayAvailability;
import com.keyloop.assessment.scheduler.domain.Availability;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Start times on a date when a bay and a qualified technician are both free for the whole job. Times are UTC. */
public record AvailabilityResponse(
        UUID dealershipId,
        String serviceTypeCode,
        LocalDate date,
        String timeZone,
        long durationMinutes,
        List<AvailableSlot> slots) {

    public record AvailableSlot(Instant startTime, Instant endTime, int freeServiceBays, int freeTechnicians) {

        static AvailableSlot from(Availability availability) {
            return new AvailableSlot(availability.slot().start(), availability.slot().end(),
                    availability.freeBays().size(), availability.freeTechnicians().size());
        }
    }

    public static AvailabilityResponse from(DayAvailability day) {
        return new AvailabilityResponse(
                day.dealership().id(),
                day.serviceType().code(),
                day.date(),
                day.dealership().openingHours().zone().getId(),
                day.serviceType().duration().toMinutes(),
                day.slots().stream().map(AvailableSlot::from).toList());
    }
}
