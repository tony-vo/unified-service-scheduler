package com.keyloop.assessment.testsupport;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Builds isolated fixtures with plain SQL. Every test creates its own dealership, bays, technicians and vehicles
 * with fresh ids, so tests never see each other's bookings and need no clean-up.
 */
public final class TestData {

    public static final String GENERAL_SERVICE = "GENERAL_SERVICE";
    public static final String EV_HIGH_VOLTAGE = "EV_HIGH_VOLTAGE";
    public static final String TYRES = "TYRES";

    /** 60 minutes; needs GENERAL_SERVICE. */
    public static final String OIL_CHANGE = "TEST_OIL_CHANGE";
    /** 120 minutes; needs EV_HIGH_VOLTAGE. */
    public static final String EV_CHECK = "TEST_EV_CHECK";
    /** 90 minutes; needs TYRES. */
    public static final String TYRE_CHANGE = "TEST_TYRE_CHANGE";

    private static final String VIN_ALPHABET = "ABCDEFGHJKLMNPRSTUVWXYZ0123456789";
    private static final DayOfWeek[] WEEKDAYS = {
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY};

    private final JdbcTemplate jdbc;

    public TestData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        jdbc.update("""
                INSERT INTO service_type (code, name, duration_minutes, required_skill) VALUES
                    (?, 'Test oil change', 60, 'GENERAL_SERVICE'),
                    (?, 'Test EV battery check', 120, 'EV_HIGH_VOLTAGE'),
                    (?, 'Test tyre change', 90, 'TYRES')
                ON CONFLICT (code) DO NOTHING
                """, OIL_CHANGE, EV_CHECK, TYRE_CHANGE);
    }

    public record CustomerVehicle(UUID customerId, UUID vehicleId) {
    }

    /** A dealership in Europe/London, open Monday to Friday 08:00-18:00 local time. */
    public UUID dealership() {
        return dealership("Europe/London", LocalTime.of(8, 0), LocalTime.of(18, 0), WEEKDAYS);
    }

    public UUID dealership(String zone, LocalTime opensAt, LocalTime closesAt, DayOfWeek... openDays) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO dealership (id, name, time_zone) VALUES (?, ?, ?)",
                id, "Test dealership " + id.toString().substring(0, 8), zone);
        for (DayOfWeek day : openDays.length == 0 ? WEEKDAYS : openDays) {
            jdbc.update("INSERT INTO opening_hours (dealership_id, day_of_week, opens_at, closes_at) VALUES (?, ?, ?, ?)",
                    id, day.getValue(), opensAt, closesAt);
        }
        return id;
    }

    public UUID bay(UUID dealershipId, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO service_bay (id, dealership_id, name) VALUES (?, ?, ?)", id, dealershipId, name);
        return id;
    }

    public UUID technician(UUID dealershipId, String name, String... skills) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO technician (id, dealership_id, name) VALUES (?, ?, ?)", id, dealershipId, name);
        for (String skill : skills) {
            jdbc.update("INSERT INTO technician_skill (technician_id, skill) VALUES (?, ?)", id, skill);
        }
        return id;
    }

    public CustomerVehicle customerWithVehicle() {
        UUID customerId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID();
        jdbc.update("INSERT INTO customer (id, name) VALUES (?, ?)", customerId, "Test customer");
        jdbc.update("INSERT INTO vehicle (id, customer_id, vin, make, model, model_year) VALUES (?, ?, ?, 'Test', 'Car', 2024)",
                vehicleId, customerId, randomVin());
        return new CustomerVehicle(customerId, vehicleId);
    }

    /** Inserts a confirmed appointment directly, bypassing the service: for constraint tests and staged races. */
    public UUID insertConfirmedAppointment(UUID dealershipId, CustomerVehicle vehicle, UUID technicianId, UUID bayId,
                                           Instant start, Instant end) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO appointment (id, dealership_id, customer_id, vehicle_id, service_type_code, technician_id,
                                         service_bay_id, start_time, end_time, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'CONFIRMED', now(), now())
                """, id, dealershipId, vehicle.customerId(), vehicle.vehicleId(), OIL_CHANGE, technicianId, bayId,
                OffsetDateTime.ofInstant(start, ZoneOffset.UTC), OffsetDateTime.ofInstant(end, ZoneOffset.UTC));
        return id;
    }

    public void cancelDirectly(UUID appointmentId) {
        jdbc.update("UPDATE appointment SET status = 'CANCELLED' WHERE id = ?", appointmentId);
    }

    public int confirmedAppointments(UUID dealershipId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM appointment WHERE dealership_id = ? AND status = 'CONFIRMED'", Integer.class, dealershipId);
        return count == null ? 0 : count;
    }

    private static String randomVin() {
        StringBuilder vin = new StringBuilder(17);
        for (int i = 0; i < 17; i++) {
            vin.append(VIN_ALPHABET.charAt(ThreadLocalRandom.current().nextInt(VIN_ALPHABET.length())));
        }
        return vin.toString();
    }
}
