package com.keyloop.assessment.scheduler.domain;

import java.util.Objects;

/** A request the scheduler understood but refused, with the {@link ErrorCode} that says why. */
public class SchedulingException extends RuntimeException {

    private final ErrorCode code;

    public SchedulingException(ErrorCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code");
    }

    public ErrorCode code() {
        return code;
    }
}
