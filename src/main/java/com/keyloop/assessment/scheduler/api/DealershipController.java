package com.keyloop.assessment.scheduler.api;

import com.keyloop.assessment.scheduler.api.dto.AppointmentResponse;
import com.keyloop.assessment.scheduler.api.dto.AvailabilityResponse;
import com.keyloop.assessment.scheduler.api.dto.DealershipResponse;
import com.keyloop.assessment.scheduler.api.dto.ProblemResponse;
import com.keyloop.assessment.scheduler.application.AppointmentQueryService;
import com.keyloop.assessment.scheduler.application.AvailabilityService;
import com.keyloop.assessment.scheduler.application.ReferenceDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/dealerships", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Dealerships", description = "Dealerships, their free start times and their day sheets")
public class DealershipController {

    private final ReferenceDataService referenceData;
    private final AvailabilityService availability;
    private final AppointmentQueryService appointments;

    public DealershipController(ReferenceDataService referenceData, AvailabilityService availability,
                                AppointmentQueryService appointments) {
        this.referenceData = referenceData;
        this.availability = availability;
        this.appointments = appointments;
    }

    @GetMapping
    @Operation(summary = "List dealerships with their time zone and opening hours")
    public List<DealershipResponse> list() {
        return referenceData.dealerships().stream().map(DealershipResponse::from).toList();
    }

    @GetMapping("/{dealershipId}/availability")
    @Operation(summary = "Free start times for a service on a date",
            description = "Start times on the 15-minute grid when a service bay and a qualified technician are both "
                    + "free for the whole job. A snapshot with no hold: booking re-checks everything.")
    @ApiResponse(responseCode = "200", description = "Free start times, possibly none")
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND: unknown dealership or service type",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    @ApiResponse(responseCode = "422", description = "SERVICE_NOT_OFFERED: no technician at the dealership holds the skill",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    public AvailabilityResponse availability(
            @PathVariable UUID dealershipId,
            @Parameter(description = "Service type code", example = "OIL_CHANGE")
            @RequestParam("serviceType") @NotBlank String serviceTypeCode,
            @Parameter(description = "Local date at the dealership", example = "2027-01-12")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return AvailabilityResponse.from(availability.availableSlots(dealershipId, serviceTypeCode.strip(), date));
    }

    @GetMapping("/{dealershipId}/appointments")
    @Operation(summary = "The dealership's day sheet: every appointment starting on a local date")
    @ApiResponse(responseCode = "200", description = "Appointments in start order, confirmed and cancelled")
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND: unknown dealership",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    public List<AppointmentResponse> daySheet(
            @PathVariable UUID dealershipId,
            @Parameter(description = "Local date at the dealership", example = "2027-01-12")
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return appointments.daySheet(dealershipId, date).stream().map(AppointmentResponse::from).toList();
    }
}
