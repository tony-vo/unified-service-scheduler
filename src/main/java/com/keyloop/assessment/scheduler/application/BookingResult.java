package com.keyloop.assessment.scheduler.application;

/**
 * The outcome of a successful booking call. {@code replayed} is true when the request repeated an earlier
 * Idempotency-Key and the original appointment was returned instead of booking again.
 */
public record BookingResult(AppointmentDetails appointment, boolean replayed) {
}
