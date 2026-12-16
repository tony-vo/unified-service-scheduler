package com.keyloop.assessment.scheduler.persistence;

import com.keyloop.assessment.scheduler.domain.AppointmentStatus;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * A booked appointment. The table's exclusion constraints (see V1__create_schema.sql) reject any confirmed row
 * whose time range overlaps another confirmed row for the same bay, technician or vehicle.
 */
@Entity
@Table(name = "appointment")
public class AppointmentEntity {

    @Id
    private UUID id;

    @Column(name = "dealership_id", nullable = false)
    private UUID dealershipId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "vehicle_id", nullable = false)
    private UUID vehicleId;

    @Column(name = "service_type_code", nullable = false)
    private String serviceTypeCode;

    @Column(name = "technician_id", nullable = false)
    private UUID technicianId;

    @Column(name = "service_bay_id", nullable = false)
    private UUID serviceBayId;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AppointmentStatus status;

    private String notes;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic-locking version; also tells Spring Data that a new row with an assigned id needs an INSERT. */
    @Version
    private Long version;

    protected AppointmentEntity() {
    }

    public static AppointmentEntity confirmed(UUID dealershipId, UUID customerId, UUID vehicleId, String serviceTypeCode,
                                              UUID technicianId, UUID serviceBayId, TimeSlot slot, String notes,
                                              String idempotencyKey, Instant now) {
        AppointmentEntity appointment = new AppointmentEntity();
        appointment.id = UUID.randomUUID();
        appointment.dealershipId = dealershipId;
        appointment.customerId = customerId;
        appointment.vehicleId = vehicleId;
        appointment.serviceTypeCode = serviceTypeCode;
        appointment.technicianId = technicianId;
        appointment.serviceBayId = serviceBayId;
        appointment.startTime = slot.start();
        appointment.endTime = slot.end();
        appointment.status = AppointmentStatus.CONFIRMED;
        appointment.notes = notes;
        appointment.idempotencyKey = idempotencyKey;
        appointment.createdAt = now;
        appointment.updatedAt = now;
        return appointment;
    }

    public UUID getId() {
        return id;
    }

    public UUID getDealershipId() {
        return dealershipId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getVehicleId() {
        return vehicleId;
    }

    public String getServiceTypeCode() {
        return serviceTypeCode;
    }

    public UUID getTechnicianId() {
        return technicianId;
    }

    public UUID getServiceBayId() {
        return serviceBayId;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public TimeSlot slot() {
        return new TimeSlot(startTime, endTime);
    }
}
