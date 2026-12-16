package com.keyloop.assessment.scheduler.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AppointmentRepository extends JpaRepository<AppointmentEntity, UUID> {

    /** Confirmed appointments at a dealership whose time range overlaps {@code [from, to)}. */
    @Query("""
            select a from AppointmentEntity a
            where a.dealershipId = :dealershipId
              and a.status = com.keyloop.assessment.scheduler.domain.AppointmentStatus.CONFIRMED
              and a.startTime < :to and a.endTime > :from
            """)
    List<AppointmentEntity> findConfirmedOverlapping(UUID dealershipId, Instant from, Instant to);

    /** Confirmed appointments for a vehicle, at any dealership, overlapping {@code [from, to)}. */
    @Query("""
            select count(a) from AppointmentEntity a
            where a.vehicleId = :vehicleId
              and a.status = com.keyloop.assessment.scheduler.domain.AppointmentStatus.CONFIRMED
              and a.startTime < :to and a.endTime > :from
            """)
    long countConfirmedOverlappingForVehicle(UUID vehicleId, Instant from, Instant to);

    /** The same appointments as {@link #countConfirmedOverlappingForVehicle}, for checking many slots at once. */
    @Query("""
            select a from AppointmentEntity a
            where a.vehicleId = :vehicleId
              and a.status = com.keyloop.assessment.scheduler.domain.AppointmentStatus.CONFIRMED
              and a.startTime < :to and a.endTime > :from
            """)
    List<AppointmentEntity> findConfirmedOverlappingForVehicle(UUID vehicleId, Instant from, Instant to);

    Optional<AppointmentEntity> findByIdempotencyKey(String idempotencyKey);

    /** Every appointment, confirmed or cancelled, starting in {@code [from, to)}: a dealership's day sheet. */
    @Query("""
            select a from AppointmentEntity a
            where a.dealershipId = :dealershipId and a.startTime >= :from and a.startTime < :to
            order by a.startTime, a.id
            """)
    List<AppointmentEntity> findStartingBetween(UUID dealershipId, Instant from, Instant to);

    /**
     * Cancels in one conditional statement, so two concurrent cancels cannot both "win" and a cancelled
     * appointment is never cancelled twice. Returns 1 when this call cancelled it, 0 otherwise.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a
            set a.status = com.keyloop.assessment.scheduler.domain.AppointmentStatus.CANCELLED,
                a.updatedAt = :now,
                a.version = a.version + 1
            where a.id = :id
              and a.status = com.keyloop.assessment.scheduler.domain.AppointmentStatus.CONFIRMED
            """)
    int cancelIfConfirmed(UUID id, Instant now);
}
