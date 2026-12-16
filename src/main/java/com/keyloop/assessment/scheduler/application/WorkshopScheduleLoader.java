package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.domain.Booking;
import com.keyloop.assessment.scheduler.domain.ServiceBay;
import com.keyloop.assessment.scheduler.domain.Technician;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import com.keyloop.assessment.scheduler.domain.WorkshopSchedule;
import com.keyloop.assessment.scheduler.persistence.AppointmentRepository;
import com.keyloop.assessment.scheduler.persistence.ServiceBayEntity;
import com.keyloop.assessment.scheduler.persistence.TechnicianEntity;
import com.keyloop.assessment.scheduler.persistence.ServiceBayRepository;
import com.keyloop.assessment.scheduler.persistence.TechnicianRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Loads a dealership's {@link WorkshopSchedule} for a period in three indexed queries: active bays, active
 * technicians with their skills, and confirmed bookings overlapping the period.
 */
@Component
public class WorkshopScheduleLoader {

    private final ServiceBayRepository bays;
    private final TechnicianRepository technicians;
    private final AppointmentRepository appointments;

    public WorkshopScheduleLoader(ServiceBayRepository bays, TechnicianRepository technicians,
                                  AppointmentRepository appointments) {
        this.bays = bays;
        this.technicians = technicians;
        this.appointments = appointments;
    }

    public WorkshopSchedule load(UUID dealershipId, TimeSlot period) {
        List<ServiceBay> activeBays = bays.findByDealershipIdAndActiveTrue(dealershipId).stream()
                .map(ServiceBayEntity::toDomain)
                .toList();
        List<Technician> activeTechnicians = technicians.findByDealershipIdAndActiveTrue(dealershipId).stream()
                .map(TechnicianEntity::toDomain)
                .toList();
        List<Booking> bookings = appointments.findConfirmedOverlapping(dealershipId, period.start(), period.end()).stream()
                .map(appointment -> new Booking(appointment.getServiceBayId(), appointment.getTechnicianId(), appointment.slot()))
                .toList();
        return new WorkshopSchedule(activeBays, activeTechnicians, bookings);
    }
}
