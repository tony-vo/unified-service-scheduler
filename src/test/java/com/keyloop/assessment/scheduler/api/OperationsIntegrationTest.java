package com.keyloop.assessment.scheduler.api;

import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static com.keyloop.assessment.testsupport.TestData.OIL_CHANGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.keyloop.assessment.scheduler.IntegrationTest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** What operators rely on: health probes for the orchestrator and business metrics for dashboards and alerts. */
class OperationsIntegrationTest extends IntegrationTest {

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void probesReportUpAndReadinessChecksTheDatabase() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    @Test
    void everyBookingIsCountedAndTimedByOutcome() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.technician(dealership, "Ava", GENERAL_SERVICE);
        double confirmedBefore = bookings("confirmed", "none");
        double unavailableBefore = bookings("unavailable", "SLOT_UNAVAILABLE");
        double pastBefore = bookings("rejected", "START_TIME_IN_PAST");
        long timedBefore = timed("confirmed");

        book(dealership, "2027-01-12T10:00:00Z").andExpect(status().isCreated());
        book(dealership, "2027-01-12T10:00:00Z").andExpect(status().isConflict());
        book(dealership, "2027-01-11T08:00:00Z").andExpect(status().isUnprocessableContent());

        assertThat(bookings("confirmed", "none") - confirmedBefore).isEqualTo(1.0);
        assertThat(bookings("unavailable", "SLOT_UNAVAILABLE") - unavailableBefore).isEqualTo(1.0);
        assertThat(bookings("rejected", "START_TIME_IN_PAST") - pastBefore).isEqualTo(1.0);
        assertThat(timed("confirmed") - timedBefore).isEqualTo(1);
    }

    private ResultActions book(UUID dealership, String startTime) throws Exception {
        return mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON)
                .content(bookingJson(dealership, data.customerWithVehicle(), OIL_CHANGE, startTime)));
    }

    private double bookings(String outcome, String reason) {
        Counter counter = meterRegistry.find("scheduler.bookings").tags("outcome", outcome, "reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }

    private long timed(String outcome) {
        Timer timer = meterRegistry.find("scheduler.booking.duration").tag("outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }
}
