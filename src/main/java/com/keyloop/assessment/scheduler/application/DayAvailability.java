package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.domain.Availability;
import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.ServiceType;
import java.time.LocalDate;
import java.util.List;

/** The bookable start times for one service type at one dealership on one local date. */
public record DayAvailability(Dealership dealership, ServiceType serviceType, LocalDate date, List<Availability> slots) {
}
