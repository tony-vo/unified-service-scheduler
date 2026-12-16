package com.keyloop.assessment.scheduler.api;

import static com.keyloop.assessment.scheduler.api.BookingApiIntegrationTest.problem;
import static com.keyloop.assessment.testsupport.TestData.EV_CHECK;
import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static com.keyloop.assessment.testsupport.TestData.OIL_CHANGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.keyloop.assessment.scheduler.IntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AvailabilityApiIntegrationTest extends IntegrationTest {

    @Test
    void listsStartTimesWhenABayAndAQualifiedTechnicianAreFreeForTheWholeJob() throws Exception {
        UUID dealership = data.dealership();
        UUID bay = data.bay(dealership, "Bay 1");
        data.bay(dealership, "Bay 2");
        UUID ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
        data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                tuesdayAt("10:00"), tuesdayAt("11:00"));

        // Ava is the only technician, so any hour overlapping 10:00-11:00 is gone: 09:15 to 10:45.
        availability(dealership, OIL_CHANGE, "2027-01-12")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dealershipId").value(dealership.toString()))
                .andExpect(jsonPath("$.serviceTypeCode").value(OIL_CHANGE))
                .andExpect(jsonPath("$.timeZone").value("Europe/London"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.slots", hasSize(37 - 7)))
                .andExpect(jsonPath("$.slots[0].startTime").value("2027-01-12T08:00:00Z"))
                .andExpect(jsonPath("$.slots[0].endTime").value("2027-01-12T09:00:00Z"))
                .andExpect(jsonPath("$.slots[0].freeServiceBays").value(2))
                .andExpect(jsonPath("$.slots[0].freeTechnicians").value(1))
                .andExpect(jsonPath("$.slots[*].startTime", hasItems("2027-01-12T09:00:00Z", "2027-01-12T11:00:00Z")))
                .andExpect(jsonPath("$.slots[*].startTime", not(hasItem("2027-01-12T09:15:00Z"))))
                .andExpect(jsonPath("$.slots[*].startTime", not(hasItem("2027-01-12T10:45:00Z"))));
    }

    @Test
    void everyListedStartTimeCanBeBooked() throws Exception {
        UUID dealership = data.dealership();
        UUID bay = data.bay(dealership, "Bay 1");
        UUID ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
        data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                tuesdayAt("08:00"), tuesdayAt("12:00"));
        data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                tuesdayAt("13:00"), tuesdayAt("17:00"));

        List<String> starts = JsonPath.read(availability(dealership, OIL_CHANGE, "2027-01-12")
                .andReturn().getResponse().getContentAsString(), "$.slots[*].startTime");

        assertThat(starts)
                .containsExactly("2027-01-12T12:00:00Z", "2027-01-12T17:00:00Z");
        for (String start : starts) {
            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(dealership, data.customerWithVehicle(), OIL_CHANGE, start)))
                    .andExpect(status().isCreated());
        }
        availability(dealership, OIL_CHANGE, "2027-01-12").andExpect(jsonPath("$.slots", hasSize(0)));
    }

    @Test
    void todayListsOnlyStartTimesAfterNow() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.technician(dealership, "Ava", GENERAL_SERVICE);

        availability(dealership, OIL_CHANGE, "2027-01-11")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[0].startTime").value("2027-01-11T09:15:00Z"));
    }

    @Test
    void aClosedDayHasNoStartTimes() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.technician(dealership, "Ava", GENERAL_SERVICE);

        availability(dealership, OIL_CHANGE, "2027-01-16")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots", hasSize(0)));
    }

    @Test
    void daysOutsideTheBookingWindowHaveNoStartTimes() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.technician(dealership, "Ava", GENERAL_SERVICE);

        for (String date : List.of("2027-01-08", "2028-01-11", "+999999999-12-31")) {
            availability(dealership, OIL_CHANGE, date)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.slots", hasSize(0)));
        }
    }

    @Test
    void aServiceNoTechnicianIsQualifiedForIsNotOffered() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.technician(dealership, "Ava", GENERAL_SERVICE);

        availability(dealership, EV_CHECK, "2027-01-12").andExpect(problem(422, "SERVICE_NOT_OFFERED"));
    }

    @Test
    void unknownDealershipsAndServicesAreNotFound() throws Exception {
        UUID dealership = data.dealership();

        availability(UUID.randomUUID(), OIL_CHANGE, "2027-01-12").andExpect(problem(404, "RESOURCE_NOT_FOUND"));
        availability(dealership, "NO_SUCH_SERVICE", "2027-01-12").andExpect(problem(404, "RESOURCE_NOT_FOUND"));
    }

    @Test
    void parametersAreValidated() throws Exception {
        UUID dealership = data.dealership();

        mvc.perform(get("/api/v1/dealerships/{id}/availability", dealership).param("serviceType", OIL_CHANGE))
                .andExpect(problem(400, "VALIDATION_FAILED"));
        availability(dealership, OIL_CHANGE, "12/01/2027").andExpect(problem(400, "VALIDATION_FAILED"));
        availability(dealership, " ", "2027-01-12")
                .andExpect(problem(400, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("serviceType"));
    }

    @Test
    void aValuePostgresCannotStoreIsRefusedAsInvalidNotAsAServerError() throws Exception {
        UUID dealership = data.dealership();

        availability(dealership, OIL_CHANGE + "\0", "2027-01-12").andExpect(problem(400, "VALIDATION_FAILED"));
    }

    private ResultActions availability(UUID dealershipId, String serviceType, String date) throws Exception {
        return mvc.perform(get("/api/v1/dealerships/{id}/availability", dealershipId)
                .param("serviceType", serviceType)
                .param("date", date));
    }
}
