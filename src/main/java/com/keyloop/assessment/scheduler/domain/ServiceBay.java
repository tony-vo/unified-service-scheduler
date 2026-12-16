package com.keyloop.assessment.scheduler.domain;

import java.util.Objects;
import java.util.UUID;

/** A workshop bay that can host one job at a time. Any active bay can host any service (assumption A3). */
public record ServiceBay(UUID id, String name) {

    public ServiceBay {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
