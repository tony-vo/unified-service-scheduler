package com.keyloop.assessment.scheduler.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * No bay or no qualified technician is free for the whole requested slot. Carries what was missing and the next
 * free start times, so the client can offer an alternative instead of a dead end.
 */
public class SlotUnavailableException extends SchedulingException {

    private final Set<MissingResource> missingResources;
    private final List<TimeSlot> alternatives;

    public SlotUnavailableException(String message, Set<MissingResource> missingResources, List<TimeSlot> alternatives) {
        super(ErrorCode.SLOT_UNAVAILABLE, message);
        EnumSet<MissingResource> copy = EnumSet.noneOf(MissingResource.class);
        copy.addAll(missingResources);
        this.missingResources = Collections.unmodifiableSet(copy);
        this.alternatives = List.copyOf(alternatives);
    }

    public Set<MissingResource> missingResources() {
        return missingResources;
    }

    public List<TimeSlot> alternatives() {
        return alternatives;
    }
}
