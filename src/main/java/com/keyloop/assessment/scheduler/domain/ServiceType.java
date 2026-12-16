package com.keyloop.assessment.scheduler.domain;

import java.time.Duration;
import java.util.Objects;

/**
 * An entry in the service catalogue. Its duration is fixed and the bay and technician are held for all of it
 * (assumption A5); only technicians holding {@code requiredSkill} may do the work (A4).
 */
public record ServiceType(String code, String name, Duration duration, String requiredSkill) {

    public ServiceType {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(requiredSkill, "requiredSkill");
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("A service type needs a positive duration: " + duration);
        }
    }
}
