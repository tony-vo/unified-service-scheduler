package com.keyloop.assessment.scheduler.persistence;

import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;

/**
 * Recognises the PostgreSQL errors that mean "a concurrent transaction got there first".
 *
 * <p>The SQLSTATE is read from the root {@link SQLException} rather than from a Spring or Hibernate exception
 * type, because how each layer wraps an exclusion violation is an implementation detail that has changed
 * between versions. The SQLSTATE is part of PostgreSQL's documented contract.
 */
public final class PostgresErrors {

    /** {@code exclusion_violation}: an overlapping booking for the same bay, technician or vehicle won. */
    public static final String EXCLUSION_VIOLATION = "23P01";

    /** {@code unique_violation}: for example, a concurrent request with the same Idempotency-Key won. */
    public static final String UNIQUE_VIOLATION = "23505";

    /**
     * {@code deadlock_detected}: two inserts that conflict on an exclusion constraint can each wait for the other,
     * and PostgreSQL aborts one of them.
     */
    public static final String DEADLOCK_DETECTED = "40P01";

    /** {@code serialization_failure}: a concurrent update made this transaction's reads stale. */
    public static final String SERIALIZATION_FAILURE = "40001";

    /** {@code lock_not_available}: waited longer than {@code lock_timeout}, typically for a busy workshop day. */
    public static final String LOCK_NOT_AVAILABLE = "55P03";

    private static final Set<String> LOST_RACE = Set.of(
            EXCLUSION_VIOLATION, UNIQUE_VIOLATION, DEADLOCK_DETECTED, SERIALIZATION_FAILURE, LOCK_NOT_AVAILABLE);

    private PostgresErrors() {
    }

    /** True when a concurrent transaction got in the way, so a fresh attempt may succeed. */
    public static boolean isLostRace(Throwable error) {
        return sqlState(error).filter(LOST_RACE::contains).isPresent();
    }

    /** True for PostgreSQL's data exceptions (class 22), such as text containing a NUL character. */
    public static boolean isInvalidData(Throwable error) {
        return sqlState(error).filter(state -> state.startsWith("22")).isPresent();
    }

    public static Optional<String> sqlState(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return Optional.of(sql.getSQLState());
            }
        }
        return Optional.empty();
    }
}
