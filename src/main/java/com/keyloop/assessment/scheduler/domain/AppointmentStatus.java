package com.keyloop.assessment.scheduler.domain;

/**
 * Lifecycle of an appointment. Only {@code CONFIRMED} appointments hold a bay, a technician and a vehicle: the
 * database exclusion constraints apply to them alone, so cancelling frees the resources immediately.
 */
public enum AppointmentStatus {
    CONFIRMED,
    CANCELLED
}
