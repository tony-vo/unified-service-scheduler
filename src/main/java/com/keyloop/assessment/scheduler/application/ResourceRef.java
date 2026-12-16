package com.keyloop.assessment.scheduler.application;

import java.util.UUID;

/** A technician or service bay as shown to clients: its id and display name. */
public record ResourceRef(UUID id, String name) {
}
