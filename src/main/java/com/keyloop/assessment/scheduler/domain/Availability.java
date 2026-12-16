package com.keyloop.assessment.scheduler.domain;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The bays and qualified technicians that are free for the whole of one slot. */
public record Availability(TimeSlot slot, List<ServiceBay> freeBays, List<Technician> freeTechnicians) {

    public Availability {
        freeBays = List.copyOf(freeBays);
        freeTechnicians = List.copyOf(freeTechnicians);
    }

    /** A slot is bookable only when a bay and a qualified technician are both free for its whole duration. */
    public boolean isBookable() {
        return !freeBays.isEmpty() && !freeTechnicians.isEmpty();
    }

    public Set<MissingResource> missingResources() {
        Set<MissingResource> missing = EnumSet.noneOf(MissingResource.class);
        if (freeBays.isEmpty()) {
            missing.add(MissingResource.SERVICE_BAY);
        }
        if (freeTechnicians.isEmpty()) {
            missing.add(MissingResource.QUALIFIED_TECHNICIAN);
        }
        return missing;
    }
}
