package com.keyloop.assessment.scheduler.domain;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A technician and the skills they hold. A technician is qualified for a service type when they hold its one
 * required skill (assumption A4), and is available whenever the dealership is open unless already booked (A2).
 */
public record Technician(UUID id, String name, Set<String> skills) {

    public Technician {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        skills = Set.copyOf(skills);
    }

    public boolean isQualifiedFor(String skill) {
        return skills.contains(skill);
    }
}
