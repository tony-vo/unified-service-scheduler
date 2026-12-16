package com.keyloop.assessment.scheduler.application;

import com.keyloop.assessment.scheduler.domain.Dealership;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.ResourceNotFoundException;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.scheduler.domain.ServiceType;
import com.keyloop.assessment.scheduler.persistence.CustomerRepository;
import com.keyloop.assessment.scheduler.persistence.DealershipEntity;
import com.keyloop.assessment.scheduler.persistence.DealershipRepository;
import com.keyloop.assessment.scheduler.persistence.ServiceTypeEntity;
import com.keyloop.assessment.scheduler.persistence.ServiceTypeRepository;
import com.keyloop.assessment.scheduler.persistence.VehicleEntity;
import com.keyloop.assessment.scheduler.persistence.VehicleRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the reference data a booking depends on, turning missing records into RESOURCE_NOT_FOUND. */
@Service
@Transactional(readOnly = true)
public class ReferenceDataService {

    private final DealershipRepository dealerships;
    private final ServiceTypeRepository serviceTypes;
    private final CustomerRepository customers;
    private final VehicleRepository vehicles;

    public ReferenceDataService(DealershipRepository dealerships, ServiceTypeRepository serviceTypes,
                                CustomerRepository customers, VehicleRepository vehicles) {
        this.dealerships = dealerships;
        this.serviceTypes = serviceTypes;
        this.customers = customers;
        this.vehicles = vehicles;
    }

    public List<Dealership> dealerships() {
        return dealerships.findAllByOrderByNameAsc().stream().map(DealershipEntity::toDomain).toList();
    }

    public Dealership dealership(UUID id) {
        return dealerships.findById(id)
                .map(DealershipEntity::toDomain)
                .orElseThrow(() -> new ResourceNotFoundException("Dealership", id));
    }

    public List<ServiceType> serviceTypes() {
        return serviceTypes.findAllByOrderByCodeAsc().stream().map(ServiceTypeEntity::toDomain).toList();
    }

    public ServiceType serviceType(String code) {
        return serviceTypes.findById(code)
                .map(ServiceTypeEntity::toDomain)
                .orElseThrow(() -> new ResourceNotFoundException("Service type", code));
    }

    /** Checks the customer and vehicle exist and that the vehicle belongs to the customer (assumption A7). */
    public void requireVehicleOwnedBy(UUID vehicleId, UUID customerId) {
        if (!customers.existsById(customerId)) {
            throw new ResourceNotFoundException("Customer", customerId);
        }
        VehicleEntity vehicle = vehicles.findById(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle", vehicleId));
        if (!vehicle.getCustomerId().equals(customerId)) {
            throw new SchedulingException(ErrorCode.VEHICLE_NOT_OWNED_BY_CUSTOMER,
                    "Vehicle " + vehicleId + " is not registered to customer " + customerId + ".");
        }
    }
}
