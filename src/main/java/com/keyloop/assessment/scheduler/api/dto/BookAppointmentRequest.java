package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.application.BookAppointmentCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.UUID;

@Schema(description = "A request for a service appointment. The service chooses the technician and the bay.")
public record BookAppointmentRequest(
        @Schema(example = "d1000000-0000-0000-0000-000000000001")
        @NotNull UUID dealershipId,

        @Schema(example = "c1000000-0000-0000-0000-000000000001")
        @NotNull UUID customerId,

        @Schema(example = "e1000000-0000-0000-0000-000000000001")
        @NotNull UUID vehicleId,

        @Schema(example = "OIL_CHANGE")
        @NotBlank @Size(max = 40) String serviceTypeCode,

        @Schema(description = "Desired start, ISO-8601 with an offset, on a 15-minute boundary in the dealership's local time",
                example = "2027-01-12T10:00:00Z")
        @NotNull OffsetDateTime startTime,

        @Schema(example = "Customer will wait on site")
        @Size(max = 500)
        @Pattern(regexp = "[^\\x00]*", message = "must not contain NUL characters")
        String notes) {

    public BookAppointmentCommand toCommand(String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.strip();
        return new BookAppointmentCommand(dealershipId, customerId, vehicleId, serviceTypeCode.strip(),
                startTime.toInstant(), notes, key);
    }
}
