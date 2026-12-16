package com.keyloop.assessment.scheduler.domain;

import java.util.Objects;
import java.util.UUID;

/** A confirmed appointment as scheduling sees it: the bay and technician it holds, and for how long. */
public record Booking(UUID serviceBayId, UUID technicianId, TimeSlot slot) {

    public Booking {
        Objects.requireNonNull(serviceBayId, "serviceBayId");
        Objects.requireNonNull(technicianId, "technicianId");
        Objects.requireNonNull(slot, "slot");
    }
}
