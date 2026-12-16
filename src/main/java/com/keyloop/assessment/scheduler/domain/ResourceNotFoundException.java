package com.keyloop.assessment.scheduler.domain;

/** A referenced dealership, customer, vehicle, service type or appointment does not exist. */
public class ResourceNotFoundException extends SchedulingException {

    public ResourceNotFoundException(String resource, Object id) {
        super(ErrorCode.RESOURCE_NOT_FOUND, resource + " " + id + " was not found.");
    }
}
