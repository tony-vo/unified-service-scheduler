package com.keyloop.assessment.scheduler.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleRepository extends JpaRepository<VehicleEntity, UUID> {
}
