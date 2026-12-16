package com.keyloop.assessment.scheduler.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceBayRepository extends JpaRepository<ServiceBayEntity, UUID> {

    List<ServiceBayEntity> findByDealershipIdAndActiveTrue(UUID dealershipId);

    List<ServiceBayEntity> findByDealershipId(UUID dealershipId);
}
