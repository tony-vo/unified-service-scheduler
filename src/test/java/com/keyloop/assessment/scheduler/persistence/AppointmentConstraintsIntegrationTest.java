package com.keyloop.assessment.scheduler.persistence;

import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.keyloop.assessment.scheduler.IntegrationTest;
import com.keyloop.assessment.testsupport.TestData.CustomerVehicle;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * The last line of defence: PostgreSQL itself refuses overlapping confirmed bookings, whoever writes them. These
 * tests bypass the application and insert rows directly.
 */
class AppointmentConstraintsIntegrationTest extends IntegrationTest {

    private UUID dealership;
    private UUID bay1;
    private UUID bay2;
    private UUID ava;
    private UUID ben;

    @BeforeEach
    void workshop() {
        dealership = data.dealership();
        bay1 = data.bay(dealership, "Bay 1");
        bay2 = data.bay(dealership, "Bay 2");
        ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
        ben = data.technician(dealership, "Ben", GENERAL_SERVICE);
        data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay1,
                tuesdayAt("10:00"), tuesdayAt("11:00"));
    }

    @Test
    void refusesAnOverlappingBookingForTheSameBay() {
        assertRefusedBy("appointment_bay_no_overlap", data.customerWithVehicle(), ben, bay1, "10:30", "11:30");
    }

    @Test
    void refusesAnOverlappingBookingForTheSameTechnician() {
        assertRefusedBy("appointment_technician_no_overlap", data.customerWithVehicle(), ava, bay2, "09:30", "10:30");
    }

    @Test
    void refusesAnOverlappingBookingForTheSameVehicle() {
        CustomerVehicle vehicle = data.customerWithVehicle();
        data.insertConfirmedAppointment(dealership, vehicle, ben, bay2, tuesdayAt("13:00"), tuesdayAt("14:00"));
        UUID chloe = data.technician(dealership, "Chloe", GENERAL_SERVICE);
        UUID bay3 = data.bay(dealership, "Bay 3");

        assertRefusedBy("appointment_vehicle_no_overlap", vehicle, chloe, bay3, "13:30", "14:30");
    }

    @Test
    void allowsBackToBackBookings() {
        assertThatCode(() -> insert(data.customerWithVehicle(), ava, bay1, "11:00", "12:00")).doesNotThrowAnyException();
        assertThatCode(() -> insert(data.customerWithVehicle(), ava, bay1, "09:00", "10:00")).doesNotThrowAnyException();
    }

    @Test
    void aCancelledBookingNoLongerHoldsItsResources() {
        UUID booking = insert(data.customerWithVehicle(), ben, bay2, "14:00", "15:00");
        data.cancelDirectly(booking);

        assertThatCode(() -> insert(data.customerWithVehicle(), ben, bay2, "14:00", "15:00")).doesNotThrowAnyException();
    }

    @Test
    void refusesABayFromAnotherDealership() {
        UUID otherDealership = data.dealership();
        UUID foreignBay = data.bay(otherDealership, "Bay 1");

        Throwable refused = catchThrowable(() -> insert(data.customerWithVehicle(), ben, foreignBay, "14:00", "15:00"));

        assertThat(PostgresErrors.sqlState(refused)).contains("23503");
        assertThat(refused).hasMessageContaining("appointment_bay_fk");
    }

    private void assertRefusedBy(String constraint, CustomerVehicle vehicle, UUID technician, UUID bay,
                                 String start, String end) {
        Throwable refused = catchThrowable(() -> insert(vehicle, technician, bay, start, end));

        assertThat(refused).isInstanceOf(DataAccessException.class).hasMessageContaining(constraint);
        assertThat(PostgresErrors.sqlState(refused)).contains(PostgresErrors.EXCLUSION_VIOLATION);
        assertThat(PostgresErrors.isLostRace(refused)).isTrue();
    }

    private UUID insert(CustomerVehicle vehicle, UUID technician, UUID bay, String start, String end) {
        return data.insertConfirmedAppointment(dealership, vehicle, technician, bay, tuesdayAt(start), tuesdayAt(end));
    }
}
