package com.keyloop.assessment.scheduler.api.dto;

import com.keyloop.assessment.scheduler.domain.MissingResource;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.List;

/**
 * Documents the body of every error response for the OpenAPI contract. At runtime the body is Spring's
 * {@code ProblemDetail}, whose extra properties are written at the top level, exactly as described here.
 */
@Schema(name = "Problem", description = "RFC 9457 problem details (media type application/problem+json)")
public record ProblemResponse(
        @Schema(example = "about:blank") URI type,
        @Schema(example = "Slot unavailable") String title,
        @Schema(example = "409") int status,
        @Schema(example = "No qualified technician is free for the whole of the requested time.") String detail,
        @Schema(example = "/api/v1/appointments") URI instance,

        @Schema(description = "Stable code to branch on: a value of ErrorCode such as SLOT_UNAVAILABLE or "
                + "VALIDATION_FAILED, or HTTP_<status> for protocol errors such as HTTP_405",
                example = "SLOT_UNAVAILABLE", requiredMode = Schema.RequiredMode.REQUIRED)
        String code,

        @Schema(description = "Trace id of the request; the same id is on every log line for it",
                example = "4bf92f3577b34da6a3ce929d0e0e4736")
        String traceId,

        @Schema(description = "VALIDATION_FAILED only: each invalid field, header or query parameter")
        List<FieldProblem> errors,

        @Schema(description = "SLOT_UNAVAILABLE only: what was not free for the whole requested time")
        List<MissingResource> missingResources,

        @Schema(description = "SLOT_UNAVAILABLE only: the next free start times for the same service, soonest first")
        List<TimeSlotResponse> alternatives) {

    /** One invalid input: a body field, or a header or query parameter by the name the client sent. */
    public record FieldProblem(
            @Schema(example = "startTime") String field,
            @Schema(example = "must not be null") String message) {
    }
}
