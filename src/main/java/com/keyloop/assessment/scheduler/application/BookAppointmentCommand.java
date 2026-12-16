package com.keyloop.assessment.scheduler.application;

import java.time.Instant;
import java.util.UUID;

/** A request to book: which vehicle, for which service, where and when. The service picks the bay and technician. */
public record BookAppointmentCommand(
        UUID dealershipId,
        UUID customerId,
        UUID vehicleId,
        String serviceTypeCode,
        Instant startTime,
        String notes,
        String idempotencyKey) {
}
