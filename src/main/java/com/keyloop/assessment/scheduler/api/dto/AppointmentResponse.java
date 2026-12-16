package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.application.AppointmentDetails;
import com.keyloop.assessment.scheduler.domain.AppointmentStatus;
import java.time.Instant;
import java.util.UUID;

/** An appointment, with the technician and bay the service allocated. Times are UTC. */
public record AppointmentResponse(
        UUID id,
        AppointmentStatus status,
        UUID dealershipId,
        UUID customerId,
        UUID vehicleId,
        ServiceTypeSummary serviceType,
        ResourceSummary technician,
        ResourceSummary serviceBay,
        Instant startTime,
        Instant endTime,
        String notes,
        Instant createdAt,
        Instant updatedAt) {

    public record ServiceTypeSummary(String code, String name) {
    }

    public record ResourceSummary(UUID id, String name) {
    }

    public static AppointmentResponse from(AppointmentDetails details) {
        return new AppointmentResponse(
                details.id(),
                details.status(),
                details.dealershipId(),
                details.customerId(),
                details.vehicleId(),
                new ServiceTypeSummary(details.serviceTypeCode(), details.serviceTypeName()),
                new ResourceSummary(details.technician().id(), details.technician().name()),
                new ResourceSummary(details.serviceBay().id(), details.serviceBay().name()),
                details.startTime(),
                details.endTime(),
                details.notes(),
                details.createdAt(),
                details.updatedAt());
    }
}
