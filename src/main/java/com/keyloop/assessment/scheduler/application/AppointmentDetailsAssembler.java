package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.persistence.AppointmentEntity;
import com.keyloop.assessment.scheduler.persistence.ServiceBayEntity;
import com.keyloop.assessment.scheduler.persistence.ServiceBayRepository;
import com.keyloop.assessment.scheduler.persistence.ServiceTypeEntity;
import com.keyloop.assessment.scheduler.persistence.ServiceTypeRepository;
import com.keyloop.assessment.scheduler.persistence.TechnicianEntity;
import com.keyloop.assessment.scheduler.persistence.TechnicianRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Resolves technician, bay and service-type names for appointments, in one query per kind for a whole list. */
@Component
public class AppointmentDetailsAssembler {

    private final TechnicianRepository technicians;
    private final ServiceBayRepository bays;
    private final ServiceTypeRepository serviceTypes;

    public AppointmentDetailsAssembler(TechnicianRepository technicians, ServiceBayRepository bays,
                                       ServiceTypeRepository serviceTypes) {
        this.technicians = technicians;
        this.bays = bays;
        this.serviceTypes = serviceTypes;
    }

    public AppointmentDetails toDetails(AppointmentEntity appointment) {
        return toDetails(List.of(appointment)).get(0);
    }

    public List<AppointmentDetails> toDetails(List<AppointmentEntity> appointments) {
        if (appointments.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> technicianNames = technicians.findAllById(distinct(appointments, AppointmentEntity::getTechnicianId))
                .stream().collect(Collectors.toMap(TechnicianEntity::getId, TechnicianEntity::getName));
        Map<UUID, String> bayNames = bays.findAllById(distinct(appointments, AppointmentEntity::getServiceBayId))
                .stream().collect(Collectors.toMap(ServiceBayEntity::getId, ServiceBayEntity::getName));
        Map<String, String> serviceTypeNames = serviceTypes.findAllById(distinct(appointments, AppointmentEntity::getServiceTypeCode))
                .stream().collect(Collectors.toMap(ServiceTypeEntity::getCode, ServiceTypeEntity::getName));

        return appointments.stream()
                .map(appointment -> new AppointmentDetails(
                        appointment.getId(),
                        appointment.getStatus(),
                        appointment.getDealershipId(),
                        appointment.getCustomerId(),
                        appointment.getVehicleId(),
                        appointment.getServiceTypeCode(),
                        serviceTypeNames.get(appointment.getServiceTypeCode()),
                        new ResourceRef(appointment.getTechnicianId(), technicianNames.get(appointment.getTechnicianId())),
                        new ResourceRef(appointment.getServiceBayId(), bayNames.get(appointment.getServiceBayId())),
                        appointment.getStartTime(),
                        appointment.getEndTime(),
                        appointment.getNotes(),
                        appointment.getCreatedAt(),
                        appointment.getUpdatedAt()))
                .toList();
    }

    private static <T> Set<T> distinct(Collection<AppointmentEntity> appointments, Function<AppointmentEntity, T> key) {
        return appointments.stream().map(key).collect(Collectors.toSet());
    }
}
