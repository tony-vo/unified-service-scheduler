package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.domain.TimeSlot;
import java.time.Instant;

/** A start and end time in UTC; used for the alternatives offered with a 409 SLOT_UNAVAILABLE. */
public record TimeSlotResponse(Instant startTime, Instant endTime) {

    public static TimeSlotResponse from(TimeSlot slot) {
        return new TimeSlotResponse(slot.start(), slot.end());
    }
}
