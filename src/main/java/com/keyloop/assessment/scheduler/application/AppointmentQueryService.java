package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.ResourceNotFoundException;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import com.keyloop.assessment.scheduler.persistence.AppointmentRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AppointmentQueryService {

    private final AppointmentRepository appointments;
    private final ReferenceDataService referenceData;
    private final AppointmentDetailsAssembler assembler;

    public AppointmentQueryService(AppointmentRepository appointments, ReferenceDataService referenceData,
                                   AppointmentDetailsAssembler assembler) {
        this.appointments = appointments;
        this.referenceData = referenceData;
        this.assembler = assembler;
    }

    public AppointmentDetails get(UUID appointmentId) {
        return appointments.findById(appointmentId)
                .map(assembler::toDetails)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", appointmentId));
    }

    /** Every appointment, confirmed or cancelled, starting on a local date at the dealership, in start order. */
    public List<AppointmentDetails> daySheet(UUID dealershipId, LocalDate date) {
        Dealership dealership = referenceData.dealership(dealershipId);
        TimeSlot day = dealership.openingHours().calendarDay(date);
        return assembler.toDetails(appointments.findStartingBetween(dealershipId, day.start(), day.end()));
    }
}
