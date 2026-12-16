package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.config.SchedulingProperties;
import com.keyloop.assessment.scheduler.domain.Allocation;
import com.keyloop.assessment.scheduler.domain.BookingPolicy;
import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.MissingResource;
import com.keyloop.assessment.scheduler.domain.OpeningHours;
import com.keyloop.assessment.scheduler.domain.ResourceNotFoundException;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.scheduler.domain.ServiceType;
import com.keyloop.assessment.scheduler.domain.SlotUnavailableException;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import com.keyloop.assessment.scheduler.domain.WorkshopSchedule;
import com.keyloop.assessment.scheduler.persistence.AppointmentEntity;
import com.keyloop.assessment.scheduler.persistence.AppointmentRepository;
import com.keyloop.assessment.scheduler.persistence.BookingLocks;
import com.keyloop.assessment.scheduler.persistence.PostgresErrors;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Books and cancels appointments.
 *
 * <p>Each booking attempt is one transaction. It first takes the {@link BookingLocks} for the dealership's local day
 * and for the vehicle, so requests that could compete, on any replica, queue behind each other instead of racing.
 * Holding them, it loads the day, picks a free bay and a free qualified technician, and inserts the appointment.
 * PostgreSQL's exclusion constraints check the insert as well, so an overlap written by anything that skips the
 * locks is still refused: the insert fails with SQLSTATE 23P01, the transaction rolls back, and the attempt is
 * repeated from a fresh read. Lock timeouts and deadlocks are retried the same way. After
 * {@code scheduler.max-booking-attempts} attempts the request is refused with BOOKING_CONTENTION, which the client
 * can safely retry with the same Idempotency-Key.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final ReferenceDataService referenceData;
    private final WorkshopScheduleLoader scheduleLoader;
    private final AvailabilityService availabilityService;
    private final AppointmentRepository appointments;
    private final BookingLocks locks;
    private final AppointmentDetailsAssembler assembler;
    private final BookingPolicy policy;
    private final SchedulingProperties properties;
    private final BookingMetrics metrics;
    private final ObservationRegistry observations;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate readTransaction;

    public BookingService(ReferenceDataService referenceData, WorkshopScheduleLoader scheduleLoader,
                          AvailabilityService availabilityService, AppointmentRepository appointments,
                          BookingLocks locks, AppointmentDetailsAssembler assembler, BookingPolicy policy,
                          SchedulingProperties properties,
                          BookingMetrics metrics, ObservationRegistry observations, Clock clock,
                          PlatformTransactionManager transactionManager) {
        this.referenceData = referenceData;
        this.scheduleLoader = scheduleLoader;
        this.availabilityService = availabilityService;
        this.appointments = appointments;
        this.locks = locks;
        this.assembler = assembler;
        this.policy = policy;
        this.properties = properties;
        this.metrics = metrics;
        this.observations = observations;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    public BookingResult book(BookAppointmentCommand command) {
        Timer.Sample sample = metrics.startTimer();
        String outcome = "error";
        String reason = "none";
        try {
            BookingResult result = bookOrReplay(command);
            outcome = result.replayed() ? "replayed" : "confirmed";
            return result;
        } catch (SchedulingException refused) {
            outcome = refused instanceof SlotUnavailableException ? "unavailable" : "rejected";
            reason = refused.code().name();
            log.atInfo()
                    .addKeyValue("event", "booking.refused")
                    .addKeyValue("dealershipId", command.dealershipId())
                    .addKeyValue("serviceType", command.serviceTypeCode())
                    .addKeyValue("reason", reason)
                    .log("Booking refused at dealership {} for {}: {}", command.dealershipId(), command.serviceTypeCode(), reason);
            throw refused;
        } finally {
            metrics.recordBooking(sample, outcome, reason);
        }
    }

    @Transactional
    public AppointmentDetails cancel(UUID appointmentId) {
        boolean cancelledNow = appointments.cancelIfConfirmed(appointmentId, now()) == 1;
        AppointmentEntity appointment = appointments.findById(appointmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", appointmentId));
        if (cancelledNow) {
            log.atInfo()
                    .addKeyValue("event", "appointment.cancelled")
                    .addKeyValue("appointmentId", appointmentId)
                    .addKeyValue("dealershipId", appointment.getDealershipId())
                    .log("Appointment {} cancelled; its bay and technician are free again", appointmentId);
        }
        return assembler.toDetails(appointment);
    }

    private BookingResult bookOrReplay(BookAppointmentCommand command) {
        Optional<AppointmentEntity> original = readTransaction.execute(status -> findOriginal(command));
        if (original != null && original.isPresent()) {
            return replay(original.get());
        }

        BookingRequest request = readTransaction.execute(status -> resolve(command));
        TimeSlot slot = TimeSlot.starting(command.startTime(), request.serviceType().duration());
        policy.validate(slot, request.dealership().openingHours(), clock.instant());

        for (int attempt = 1; ; attempt++) {
            Attempt result;
            try {
                result = attempt(command, request, slot, attempt);
            } catch (RuntimeException failure) {
                if (!PostgresErrors.isLostRace(failure)) {
                    throw failure;
                }
                if (attempt >= properties.maxBookingAttempts()) {
                    log.warn("Booking at dealership {} for {} was blocked by concurrent writes {} times "
                            + "(last SQLSTATE {}); giving up", command.dealershipId(), slot.start(), attempt,
                            PostgresErrors.sqlState(failure).orElse("unknown"));
                    throw new SchedulingException(ErrorCode.BOOKING_CONTENTION,
                            "Concurrent bookings kept this request from completing. Nothing was booked; "
                                    + "retry with the same Idempotency-Key.");
                }
                metrics.conflictRetry();
                log.info("Booking attempt {} at dealership {} for {} was blocked by a concurrent write ({}); "
                        + "retrying from a fresh read", attempt, command.dealershipId(), slot.start(),
                        PostgresErrors.sqlState(failure).orElse("unknown"));
                continue;
            }

            if (result instanceof Replayed replayed) {
                return replay(replayed.appointment());
            }
            if (result instanceof NoCapacity noCapacity) {
                throw slotUnavailable(request, command.vehicleId(), slot, noCapacity.missing(),
                        describe(noCapacity.missing()));
            }
            Booked booked = (Booked) result;
            AppointmentEntity appointment = booked.appointment();
            log.atInfo()
                    .addKeyValue("event", "booking.confirmed")
                    .addKeyValue("appointmentId", appointment.getId())
                    .addKeyValue("dealershipId", appointment.getDealershipId())
                    .addKeyValue("serviceType", appointment.getServiceTypeCode())
                    .addKeyValue("technicianId", appointment.getTechnicianId())
                    .addKeyValue("serviceBayId", appointment.getServiceBayId())
                    .addKeyValue("attempts", attempt)
                    .log("Booking confirmed: appointment {} at {} with technician {} in bay {}",
                            appointment.getId(), appointment.getStartTime(),
                            booked.allocation().technician().name(), booked.allocation().serviceBay().name());
            return new BookingResult(details(booked, request.serviceType()), false);
        }
    }

    /** One attempt, in its own transaction and its own trace span. */
    private Attempt attempt(BookAppointmentCommand command, BookingRequest request, TimeSlot slot, int attempt) {
        return Observation.createNotStarted("scheduler.booking.attempt", observations)
                .contextualName("booking-attempt")
                .lowCardinalityKeyValue("attempt", String.valueOf(attempt))
                .observe(() -> writeTransaction.execute(status -> allocateAndInsert(command, request, slot)));
    }

    private Attempt allocateAndInsert(BookAppointmentCommand command, BookingRequest request, TimeSlot slot) {
        Dealership dealership = request.dealership();
        OpeningHours openingHours = dealership.openingHours();
        LocalDate day = openingHours.localDateOf(slot.start());
        // Wait for competing bookings in flight, so the reads below see what they committed.
        locks.lockForBooking(dealership.id(), day, command.vehicleId());

        // A request with the same Idempotency-Key may have committed while this one waited.
        Optional<AppointmentEntity> original = findOriginal(command);
        if (original.isPresent()) {
            return new Replayed(original.get());
        }
        if (appointments.countConfirmedOverlappingForVehicle(command.vehicleId(), slot.start(), slot.end()) > 0) {
            throw new SchedulingException(ErrorCode.VEHICLE_ALREADY_BOOKED,
                    "Vehicle " + command.vehicleId() + " already has a confirmed appointment that overlaps this time.");
        }

        WorkshopSchedule schedule = scheduleLoader.load(dealership.id(), openingHours.calendarDay(day));
        String skill = request.serviceType().requiredSkill();
        AvailabilityService.requireOffered(schedule, dealership, request.serviceType());

        Optional<Allocation> allocation = schedule.allocate(slot, skill);
        if (allocation.isEmpty()) {
            return new NoCapacity(schedule.availabilityFor(slot, skill).missingResources());
        }
        AppointmentEntity appointment = AppointmentEntity.confirmed(dealership.id(), command.customerId(),
                command.vehicleId(), request.serviceType().code(), allocation.get().technician().id(),
                allocation.get().serviceBay().id(), slot, command.notes(), command.idempotencyKey(), now());
        // Flush inside the attempt so a conflict surfaces here as an exclusion violation, not at commit time.
        return new Booked(appointments.saveAndFlush(appointment), allocation.get());
    }

    private BookingRequest resolve(BookAppointmentCommand command) {
        Dealership dealership = referenceData.dealership(command.dealershipId());
        ServiceType serviceType = referenceData.serviceType(command.serviceTypeCode());
        referenceData.requireVehicleOwnedBy(command.vehicleId(), command.customerId());
        return new BookingRequest(dealership, serviceType);
    }

    private Optional<AppointmentEntity> findOriginal(BookAppointmentCommand command) {
        if (command.idempotencyKey() == null) {
            return Optional.empty();
        }
        return appointments.findByIdempotencyKey(command.idempotencyKey()).map(original -> {
            if (!isSameRequest(original, command)) {
                throw new SchedulingException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was already used for a different booking request.");
            }
            return original;
        });
    }

    private static boolean isSameRequest(AppointmentEntity original, BookAppointmentCommand command) {
        return original.getDealershipId().equals(command.dealershipId())
                && original.getCustomerId().equals(command.customerId())
                && original.getVehicleId().equals(command.vehicleId())
                && original.getServiceTypeCode().equals(command.serviceTypeCode())
                && original.getStartTime().equals(command.startTime())
                && Objects.equals(original.getNotes(), command.notes());
    }

    private BookingResult replay(AppointmentEntity original) {
        log.atInfo()
                .addKeyValue("event", "booking.replayed")
                .addKeyValue("appointmentId", original.getId())
                .log("Idempotent replay: returning appointment {} instead of booking again", original.getId());
        return new BookingResult(assembler.toDetails(original), true);
    }

    private SlotUnavailableException slotUnavailable(BookingRequest request, UUID vehicleId, TimeSlot slot,
                                                     Set<MissingResource> missing, String message) {
        List<TimeSlot> alternatives = availabilityService.nextFreeSlots(request.dealership(), request.serviceType(),
                vehicleId, slot.start(), properties.alternativesLimit());
        return new SlotUnavailableException(message, missing, alternatives);
    }

    private static String describe(Set<MissingResource> missing) {
        if (missing.contains(MissingResource.SERVICE_BAY) && missing.contains(MissingResource.QUALIFIED_TECHNICIAN)) {
            return "Neither a service bay nor a qualified technician is free for the whole of the requested time.";
        }
        if (missing.contains(MissingResource.SERVICE_BAY)) {
            return "No service bay is free for the whole of the requested time.";
        }
        return "No qualified technician is free for the whole of the requested time.";
    }

    private static AppointmentDetails details(Booked booked, ServiceType serviceType) {
        AppointmentEntity appointment = booked.appointment();
        Allocation allocation = booked.allocation();
        return new AppointmentDetails(
                appointment.getId(),
                appointment.getStatus(),
                appointment.getDealershipId(),
                appointment.getCustomerId(),
                appointment.getVehicleId(),
                serviceType.code(),
                serviceType.name(),
                new ResourceRef(allocation.technician().id(), allocation.technician().name()),
                new ResourceRef(allocation.serviceBay().id(), allocation.serviceBay().name()),
                appointment.getStartTime(),
                appointment.getEndTime(),
                appointment.getNotes(),
                appointment.getCreatedAt(),
                appointment.getUpdatedAt());
    }

    /** PostgreSQL stores microseconds; truncating here keeps POST and GET responses identical. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private record BookingRequest(Dealership dealership, ServiceType serviceType) {
    }

    private sealed interface Attempt permits Booked, Replayed, NoCapacity {
    }

    private record Booked(AppointmentEntity appointment, Allocation allocation) implements Attempt {
    }

    private record Replayed(AppointmentEntity appointment) implements Attempt {
    }

    private record NoCapacity(Set<MissingResource> missing) implements Attempt {
    }
}
