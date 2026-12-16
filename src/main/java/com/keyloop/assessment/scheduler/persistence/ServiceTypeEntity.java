package com.keyloop.assessment.scheduler.persistence;

import com.keyloop.assessment.scheduler.domain.ServiceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;

@Entity
@Table(name = "service_type")
public class ServiceTypeEntity {

    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "required_skill", nullable = false)
    private String requiredSkill;

    protected ServiceTypeEntity() {
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public ServiceType toDomain() {
        return new ServiceType(code, name, Duration.ofMinutes(durationMinutes), requiredSkill);
    }
}
