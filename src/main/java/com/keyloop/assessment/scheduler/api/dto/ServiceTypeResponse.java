package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.domain.ServiceType;

/** A catalogue entry: how long the job takes and the skill a technician needs to do it. */
public record ServiceTypeResponse(String code, String name, long durationMinutes, String requiredSkill) {

    public static ServiceTypeResponse from(ServiceType serviceType) {
        return new ServiceTypeResponse(serviceType.code(), serviceType.name(), serviceType.duration().toMinutes(),
                serviceType.requiredSkill());
    }
}
