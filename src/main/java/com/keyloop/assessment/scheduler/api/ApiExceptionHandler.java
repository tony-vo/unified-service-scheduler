package com.keyloop.assessment.scheduler.api;

import com.keyloop.assessment.scheduler.api.dto.TimeSlotResponse;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.scheduler.domain.SlotUnavailableException;
import com.keyloop.assessment.scheduler.persistence.PostgresErrors;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into RFC 9457 problem+json with a stable {@code code} for clients to branch on and the
 * {@code traceId} that support can search logs and traces by.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ObjectProvider<Tracer> tracer;

    public ApiExceptionHandler(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    @ExceptionHandler(SchedulingException.class)
    public ResponseEntity<Object> handleScheduling(SchedulingException ex, WebRequest request) {
        HttpStatus status = statusFor(ex.code());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        problem.setTitle(titleFor(ex.code()));
        problem.setProperty("code", ex.code().name());
        if (ex instanceof SlotUnavailableException unavailable) {
            problem.setProperty("missingResources", unavailable.missingResources());
            problem.setProperty("alternatives", unavailable.alternatives().stream().map(TimeSlotResponse::from).toList());
        }
        return handleExceptionInternal(ex, problem, new HttpHeaders(), status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        if (PostgresErrors.isInvalidData(ex)) {
            // PostgreSQL refused a value it cannot store or compare, such as text containing a NUL character.
            // Validation should catch these first; if one slips through, the request is at fault, not the service.
            log.warn("Request {} carried a value PostgreSQL refused: {}", request.getDescription(false), ex.getMessage());
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "A value in the request cannot be stored or searched for, such as text containing a NUL character.");
            problem.setProperty("code", ErrorCode.VALIDATION_FAILED.name());
            return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
        }
        log.error("Unhandled error while processing {}", request.getDescription(false), ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Quote the traceId when reporting it.");
        problem.setProperty("code", ErrorCode.INTERNAL_ERROR.name());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status,
                "The request body is not valid JSON, or a field has the wrong type or format. "
                        + "Times need an offset, for example 2027-01-12T10:00:00Z.");
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    /** Every Spring MVC error and every handler above passes through here; this adds the code and trace id. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        if (body == null && ex instanceof ErrorResponse errorResponse) {
            // Spring passes no body for exceptions that carry their own, such as validation failures.
            body = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        if (body instanceof ProblemDetail problem) {
            Map<String, Object> properties = problem.getProperties();
            if (properties == null || !properties.containsKey("code")) {
                problem.setProperty("code", defaultCode(statusCode));
            }
            if (ex instanceof MethodArgumentNotValidException invalid) {
                problem.setProperty("errors", fieldErrors(invalid));
            } else if (ex instanceof HandlerMethodValidationException invalid) {
                problem.setProperty("errors", parameterErrors(invalid));
            }
            currentTraceId().ifPresent(traceId -> problem.setProperty("traceId", traceId));
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    static HttpStatus statusFor(ErrorCode code) {
        return switch (code) {
            case VALIDATION_FAILED -> HttpStatus.BAD_REQUEST;
            case RESOURCE_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case SLOT_UNAVAILABLE, VEHICLE_ALREADY_BOOKED, BOOKING_CONTENTION -> HttpStatus.CONFLICT;
            case OUTSIDE_OPENING_HOURS, START_TIME_IN_PAST, BEYOND_BOOKING_HORIZON, START_TIME_NOT_ALIGNED,
                 VEHICLE_NOT_OWNED_BY_CUSTOMER, SERVICE_NOT_OFFERED, IDEMPOTENCY_KEY_REUSED -> HttpStatus.valueOf(422);
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    private static String titleFor(ErrorCode code) {
        return switch (code) {
            case VALIDATION_FAILED -> "Invalid request";
            case RESOURCE_NOT_FOUND -> "Not found";
            case SLOT_UNAVAILABLE -> "Slot unavailable";
            case VEHICLE_ALREADY_BOOKED -> "Vehicle already booked";
            case BOOKING_CONTENTION -> "Booking contention";
            case OUTSIDE_OPENING_HOURS -> "Outside opening hours";
            case START_TIME_IN_PAST -> "Start time in the past";
            case BEYOND_BOOKING_HORIZON -> "Beyond booking horizon";
            case START_TIME_NOT_ALIGNED -> "Start time not on the slot grid";
            case VEHICLE_NOT_OWNED_BY_CUSTOMER -> "Vehicle not owned by customer";
            case SERVICE_NOT_OFFERED -> "Service not offered";
            case IDEMPOTENCY_KEY_REUSED -> "Idempotency key reused";
            case INTERNAL_ERROR -> "Internal error";
        };
    }

    private static String defaultCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> ErrorCode.VALIDATION_FAILED.name();
            case 404 -> ErrorCode.RESOURCE_NOT_FOUND.name();
            case 500 -> ErrorCode.INTERNAL_ERROR.name();
            default -> "HTTP_" + status.value();
        };
    }

    private static List<Map<String, String>> fieldErrors(MethodArgumentNotValidException ex) {
        return ex.getBindingResult().getFieldErrors().stream()
                .map(error -> Map.of("field", error.getField(), "message", messageOf(error)))
                .toList();
    }

    private static List<Map<String, String>> parameterErrors(HandlerMethodValidationException ex) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors body) {
                body.getFieldErrors().forEach(error -> errors.add(Map.of("field", error.getField(), "message", messageOf(error))));
            } else {
                String name = clientNameOf(result.getMethodParameter());
                result.getResolvableErrors().forEach(error -> errors.add(Map.of("field", name, "message", messageOf(error))));
            }
        }
        return errors;
    }

    /** The name the client used: the header or query parameter name rather than the Java parameter name. */
    private static String clientNameOf(MethodParameter parameter) {
        RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
        if (header != null && !header.name().isBlank()) {
            return header.name();
        }
        RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
        if (param != null && !param.name().isBlank()) {
            return param.name();
        }
        return String.valueOf(parameter.getParameterName());
    }

    private static String messageOf(MessageSourceResolvable error) {
        return error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage();
    }

    private Optional<String> currentTraceId() {
        Tracer current = tracer.getIfAvailable();
        Span span = current == null ? null : current.currentSpan();
        return span == null ? Optional.empty() : Optional.ofNullable(span.context().traceId()).filter(id -> !id.isBlank());
    }
}
