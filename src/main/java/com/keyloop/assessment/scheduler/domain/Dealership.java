package com.keyloop.assessment.scheduler.domain;

import java.util.Objects;
import java.util.UUID;

/** A dealership's identity and its weekly opening hours. */
public record Dealership(UUID id, String name, OpeningHours openingHours) {

    public Dealership {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(openingHours, "openingHours");
    }
}
