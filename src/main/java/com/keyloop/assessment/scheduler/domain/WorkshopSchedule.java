package com.keyloop.assessment.scheduler.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * One dealership's active bays, active technicians and confirmed bookings over a period: everything needed to
 * answer "is a bay and a qualified technician free for this whole slot, and which ones should take it?".
 *
 * <p>Pure logic with no I/O. The booking service loads a schedule inside a transaction and PostgreSQL's exclusion
 * constraints re-check the answer when the appointment is inserted, so a stale read can cost a retry but never a
 * double-booking.
 */
public final class WorkshopSchedule {

    private final List<ServiceBay> bays;
    private final List<Technician> technicians;
    private final List<Booking> bookings;

    public WorkshopSchedule(List<ServiceBay> bays, List<Technician> technicians, List<Booking> bookings) {
        this.bays = List.copyOf(bays);
        this.technicians = List.copyOf(technicians);
        this.bookings = List.copyOf(bookings);
    }

    /** False when the dealership has no bay, or no technician with the skill: no time slot could ever work. */
    public boolean offers(String requiredSkill) {
        return !bays.isEmpty() && technicians.stream().anyMatch(technician -> technician.isQualifiedFor(requiredSkill));
    }

    public Availability availabilityFor(TimeSlot slot, String requiredSkill) {
        List<ServiceBay> freeBays = bays.stream()
                .filter(bay -> isFree(slot, booking -> booking.serviceBayId().equals(bay.id())))
                .toList();
        List<Technician> freeTechnicians = technicians.stream()
                .filter(technician -> technician.isQualifiedFor(requiredSkill))
                .filter(technician -> isFree(slot, booking -> booking.technicianId().equals(technician.id())))
                .toList();
        return new Availability(slot, freeBays, freeTechnicians);
    }

    /**
     * Chooses who and where. The technician is the free qualified one with the fewest booked minutes in this
     * schedule, which spreads work across the team; the bay is the first free one by name. Ties break by name,
     * then id, so the same inputs always give the same answer.
     */
    public Optional<Allocation> allocate(TimeSlot slot, String requiredSkill) {
        Availability availability = availabilityFor(slot, requiredSkill);
        if (!availability.isBookable()) {
            return Optional.empty();
        }
        Technician technician = availability.freeTechnicians().stream()
                .min(Comparator.comparingLong((Technician candidate) -> bookedMinutes(candidate.id()))
                        .thenComparing(Technician::name)
                        .thenComparing(Technician::id))
                .orElseThrow();
        ServiceBay bay = availability.freeBays().stream()
                .min(Comparator.comparing(ServiceBay::name).thenComparing(ServiceBay::id))
                .orElseThrow();
        return Optional.of(new Allocation(bay, technician));
    }

    private boolean isFree(TimeSlot slot, Predicate<Booking> holdsResource) {
        return bookings.stream()
                .filter(holdsResource)
                .noneMatch(booking -> booking.slot().overlaps(slot));
    }

    private long bookedMinutes(UUID technicianId) {
        return bookings.stream()
                .filter(booking -> booking.technicianId().equals(technicianId))
                .mapToLong(booking -> booking.slot().duration().toMinutes())
                .sum();
    }
}
