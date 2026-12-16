package com.keyloop.assessment.scheduler.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class PostgresErrorsTest {

    @Test
    void findsTheSqlStateAnywhereInTheCauseChain() {
        Exception wrapped = new DataIntegrityViolationException("could not execute statement",
                new IllegalStateException("hibernate", new SQLException("conflicting key value", "23P01")));

        assertThat(PostgresErrors.sqlState(wrapped)).contains("23P01");
    }

    @Test
    void exclusionAndUniqueViolationsAreLostRaces() {
        assertThat(PostgresErrors.isLostRace(new SQLException("overlap", PostgresErrors.EXCLUSION_VIOLATION))).isTrue();
        assertThat(PostgresErrors.isLostRace(new SQLException("duplicate", PostgresErrors.UNIQUE_VIOLATION))).isTrue();
    }

    @Test
    void deadlocksLockTimeoutsAndSerializationFailuresAreRetriedToo() {
        assertThat(PostgresErrors.isLostRace(new SQLException("deadlock", PostgresErrors.DEADLOCK_DETECTED))).isTrue();
        assertThat(PostgresErrors.isLostRace(new SQLException("lock timeout", PostgresErrors.LOCK_NOT_AVAILABLE))).isTrue();
        assertThat(PostgresErrors.isLostRace(new SQLException("serialization", PostgresErrors.SERIALIZATION_FAILURE)))
                .isTrue();
    }

    @Test
    void dataExceptionsMarkInputPostgresCannotStore() {
        assertThat(PostgresErrors.isInvalidData(new SQLException("invalid byte sequence: 0x00", "22021"))).isTrue();
        assertThat(PostgresErrors.isInvalidData(new SQLException("timestamp out of range", "22008"))).isTrue();
        assertThat(PostgresErrors.isInvalidData(new SQLException("overlap", PostgresErrors.EXCLUSION_VIOLATION))).isFalse();
    }

    @Test
    void otherErrorsAreNotRetried() {
        assertThat(PostgresErrors.isLostRace(new SQLException("foreign key", "23503"))).isFalse();
        assertThat(PostgresErrors.isLostRace(new SQLException("invalid byte sequence: 0x00", "22021"))).isFalse();
        assertThat(PostgresErrors.isLostRace(new IllegalStateException("no SQL here"))).isFalse();
        assertThat(PostgresErrors.sqlState(new RuntimeException())).isEmpty();
    }
}
