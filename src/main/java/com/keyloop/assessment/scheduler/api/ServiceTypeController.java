package com.keyloop.assessment.scheduler.api;

import com.keyloop.assessment.scheduler.api.dto.ServiceTypeResponse;
import com.keyloop.assessment.scheduler.application.ReferenceDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/service-types", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Service types", description = "The service catalogue")
public class ServiceTypeController {

    private final ReferenceDataService referenceData;

    public ServiceTypeController(ReferenceDataService referenceData) {
        this.referenceData = referenceData;
    }

    @GetMapping
    @Operation(summary = "List service types with their duration and required skill")
    public List<ServiceTypeResponse> list() {
        return referenceData.serviceTypes().stream().map(ServiceTypeResponse::from).toList();
    }
}
