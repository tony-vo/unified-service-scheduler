package com.keyloop.assessment.scheduler.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DealershipRepository extends JpaRepository<DealershipEntity, UUID> {

    @EntityGraph(attributePaths = "openingHours")
    List<DealershipEntity> findAllByOrderByNameAsc();
}
