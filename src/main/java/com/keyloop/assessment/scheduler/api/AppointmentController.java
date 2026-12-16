package com.keyloop.assessment.scheduler.api;

import com.keyloop.assessment.scheduler.api.dto.AppointmentResponse;
import com.keyloop.assessment.scheduler.api.dto.BookAppointmentRequest;
import com.keyloop.assessment.scheduler.api.dto.ProblemResponse;
import com.keyloop.assessment.scheduler.application.AppointmentQueryService;
import com.keyloop.assessment.scheduler.application.BookingResult;
import com.keyloop.assessment.scheduler.application.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping(path = "/api/v1/appointments", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Appointments", description = "Book, read and cancel service appointments")
public class AppointmentController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final BookingService bookingService;
    private final AppointmentQueryService queries;

    public AppointmentController(BookingService bookingService, AppointmentQueryService queries) {
        this.bookingService = bookingService;
        this.queries = queries;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Book a service appointment",
            description = "Checks that a service bay and a technician qualified for the service type are both free "
                    + "for the whole duration, allocates them and confirms the appointment. Retrying with the same "
                    + "Idempotency-Key returns the original appointment (header Idempotent-Replayed: true).")
    @ApiResponse(responseCode = "201", description = "Confirmed; the body names the allocated technician and bay",
            headers = {
                    @Header(name = "Location", description = "URL of the new appointment"),
                    @Header(name = REPLAYED_HEADER, description = "true when an earlier request with the same key is replayed")})
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: a field is missing or malformed",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND: unknown dealership, customer, vehicle or service type",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    @ApiResponse(responseCode = "409", description = "SLOT_UNAVAILABLE (with missingResources and alternatives), "
            + "VEHICLE_ALREADY_BOOKED, or BOOKING_CONTENTION when concurrent bookings kept winning (safe to retry with the same Idempotency-Key)",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    @ApiResponse(responseCode = "422", description = "OUTSIDE_OPENING_HOURS, START_TIME_IN_PAST, BEYOND_BOOKING_HORIZON, "
            + "START_TIME_NOT_ALIGNED, VEHICLE_NOT_OWNED_BY_CUSTOMER, SERVICE_NOT_OFFERED or IDEMPOTENCY_KEY_REUSED",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    public ResponseEntity<AppointmentResponse> book(
            @Valid @RequestBody BookAppointmentRequest request,
            @Parameter(description = "Optional client-generated key, at most 100 characters, that makes retries safe")
            @RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) @Size(max = 100) String idempotencyKey) {
        BookingResult result = bookingService.book(request.toCommand(idempotencyKey));
        AppointmentResponse body = AppointmentResponse.from(result.appointment());
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{id}")
                .buildAndExpand(body.id())
                .toUri();
        return ResponseEntity.created(location)
                .header(REPLAYED_HEADER, Boolean.toString(result.replayed()))
                .body(body);
    }

    @GetMapping("/{appointmentId}")
    @Operation(summary = "Get an appointment")
    @ApiResponse(responseCode = "200", description = "The appointment")
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    public AppointmentResponse get(@PathVariable UUID appointmentId) {
        return AppointmentResponse.from(queries.get(appointmentId));
    }

    @PostMapping("/{appointmentId}/cancel")
    @Operation(summary = "Cancel an appointment",
            description = "Frees the bay and technician at once. Cancelling an already cancelled appointment returns it unchanged.")
    @ApiResponse(responseCode = "200", description = "The cancelled appointment")
    @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemResponse.class)))
    public AppointmentResponse cancel(@PathVariable UUID appointmentId) {
        return AppointmentResponse.from(bookingService.cancel(appointmentId));
    }
}
