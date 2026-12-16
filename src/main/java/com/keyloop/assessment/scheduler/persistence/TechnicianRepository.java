package com.keyloop.assessment.scheduler.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TechnicianRepository extends JpaRepository<TechnicianEntity, UUID> {

    /** Active technicians with their skills, fetched in one query rather than one per technician. */
    @EntityGraph(attributePaths = "skills")
    List<TechnicianEntity> findByDealershipIdAndActiveTrue(UUID dealershipId);

    @EntityGraph(attributePaths = "skills")
    List<TechnicianEntity> findByDealershipId(UUID dealershipId);
}
