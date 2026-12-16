package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.domain.Dealership;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** A dealership with its weekly opening hours in local time. Days that are not listed are closed. */
public record DealershipResponse(UUID id, String name, String timeZone, List<OpeningHoursResponse> openingHours) {

    public record OpeningHoursResponse(DayOfWeek dayOfWeek, LocalTime opensAt, LocalTime closesAt) {
    }

    public static DealershipResponse from(Dealership dealership) {
        return new DealershipResponse(
                dealership.id(),
                dealership.name(),
                dealership.openingHours().zone().getId(),
                dealership.openingHours().weeklyHours().entrySet().stream()
                        .map(day -> new OpeningHoursResponse(day.getKey(), day.getValue().opensAt(), day.getValue().closesAt()))
                        .toList());
    }
}
