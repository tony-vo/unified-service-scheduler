package com.keyloop.assessment.scheduler.domain;

/** The bay and technician chosen for a booking. */
public record Allocation(ServiceBay serviceBay, Technician technician) {
}
