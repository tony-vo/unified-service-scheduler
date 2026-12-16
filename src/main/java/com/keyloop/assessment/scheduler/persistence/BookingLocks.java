package com.keyloop.assessment.scheduler.persistence;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL advisory locks that queue up bookings which could compete with each other.
 *
 * <p>Two bookings compete only when they need the same dealership's bays and technicians on the same local day, or
 * the same vehicle. A booking takes both locks before it reads anything, so it sees every competing booking that
 * committed before it and picks different resources, instead of every request in a burst choosing the same free bay
 * and all but one failing. Bookings for other dealerships, days and vehicles never wait for each other.
 *
 * <p>The locks are transaction-scoped: PostgreSQL releases them when the transaction commits or rolls back, so a
 * crashed replica cannot leave one behind. They decide the order, not the outcome: the exclusion constraints still
 * reject any overlap, including one written by a path that skips the locks.
 */
@Component
public class BookingLocks {

    // The two-integer form keeps the two kinds of key apart, and apart from Flyway's single-bigint lock.
    private static final int WORKSHOP_DAY = 1;
    private static final int VEHICLE = 2;

    private static final String LOCK = "SELECT pg_advisory_xact_lock(?, hashtext(?))";
    private static final ResultSetExtractor<Void> IGNORE_RESULT = resultSet -> null;

    private final JdbcTemplate jdbc;

    public BookingLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Waits for, then holds until the current transaction ends, the locks for booking {@code vehicleId} at a
     * dealership on a local day. They are always taken in this order, so two bookings can never each hold a lock
     * the other is waiting for. A wait longer than {@code lock_timeout} fails with SQLSTATE 55P03.
     */
    public void lockForBooking(UUID dealershipId, LocalDate day, UUID vehicleId) {
        lock(WORKSHOP_DAY, workshopDayKey(dealershipId, day));
        lock(VEHICLE, vehicleId.toString());
    }

    static String workshopDayKey(UUID dealershipId, LocalDate day) {
        return dealershipId + "/" + day;
    }

    private void lock(int kind, String key) {
        jdbc.query(LOCK, IGNORE_RESULT, kind, key);
    }
}
