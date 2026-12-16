package com.keyloop.assessment.scheduler.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceTypeRepository extends JpaRepository<ServiceTypeEntity, String> {

    List<ServiceTypeEntity> findAllByOrderByCodeAsc();
}
