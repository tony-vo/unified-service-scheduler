package com.keyloop.assessment.scheduler.persistence;

import com.keyloop.assessment.scheduler.domain.ServiceBay;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "service_bay")
public class ServiceBayEntity {

    @Id
    private UUID id;

    @Column(name = "dealership_id", nullable = false)
    private UUID dealershipId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private boolean active;

    protected ServiceBayEntity() {
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public ServiceBay toDomain() {
        return new ServiceBay(id, name);
    }
}
