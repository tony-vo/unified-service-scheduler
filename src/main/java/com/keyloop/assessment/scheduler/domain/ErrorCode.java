package com.keyloop.assessment.scheduler.domain;

/**
 * Stable, machine-readable reasons a request was refused. Clients branch on these codes, never on message text.
 * The API layer maps each code to an HTTP status.
 */
public enum ErrorCode {
    VALIDATION_FAILED,
    RESOURCE_NOT_FOUND,
    SLOT_UNAVAILABLE,
    VEHICLE_ALREADY_BOOKED,
    BOOKING_CONTENTION,
    OUTSIDE_OPENING_HOURS,
    START_TIME_IN_PAST,
    BEYOND_BOOKING_HORIZON,
    START_TIME_NOT_ALIGNED,
    VEHICLE_NOT_OWNED_BY_CUSTOMER,
    SERVICE_NOT_OFFERED,
    IDEMPOTENCY_KEY_REUSED,
    INTERNAL_ERROR
}
