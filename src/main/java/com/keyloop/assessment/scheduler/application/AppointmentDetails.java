package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.domain.AppointmentStatus;
import java.time.Instant;
import java.util.UUID;

/** An appointment with the names of the service type, technician and bay resolved, ready to return to a client. */
public record AppointmentDetails(
        UUID id,
        AppointmentStatus status,
        UUID dealershipId,
        UUID customerId,
        UUID vehicleId,
        String serviceTypeCode,
        String serviceTypeName,
        ResourceRef technician,
        ResourceRef serviceBay,
        Instant startTime,
        Instant endTime,
        String notes,
        Instant createdAt,
        Instant updatedAt) {
}
