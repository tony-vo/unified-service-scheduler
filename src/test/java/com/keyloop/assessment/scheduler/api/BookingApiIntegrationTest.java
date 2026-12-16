package com.keyloop.assessment.scheduler.api;

import static com.keyloop.assessment.testsupport.TestData.EV_CHECK;
import static com.keyloop.assessment.testsupport.TestData.EV_HIGH_VOLTAGE;
import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static com.keyloop.assessment.testsupport.TestData.OIL_CHANGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.keyloop.assessment.scheduler.IntegrationTest;
import com.keyloop.assessment.testsupport.TestData.CustomerVehicle;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;

/** The booking acceptance criteria, end to end over HTTP against PostgreSQL. */
class BookingApiIntegrationTest extends IntegrationTest {

    @Nested
    class Allocation {

        @Test
        void confirmsTheBookingWithAFreeBayAndAQualifiedTechnician() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();

            String location = book(dealership, alex, OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", containsString("/api/v1/appointments/")))
                    .andExpect(header().string(AppointmentController.REPLAYED_HEADER, "false"))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.dealershipId").value(dealership.toString()))
                    .andExpect(jsonPath("$.customerId").value(alex.customerId().toString()))
                    .andExpect(jsonPath("$.vehicleId").value(alex.vehicleId().toString()))
                    .andExpect(jsonPath("$.serviceType.code").value(OIL_CHANGE))
                    .andExpect(jsonPath("$.serviceType.name").value("Test oil change"))
                    .andExpect(jsonPath("$.technician.name").value("Ava"))
                    .andExpect(jsonPath("$.serviceBay.name").value("Bay 1"))
                    .andExpect(jsonPath("$.startTime").value("2027-01-12T10:00:00Z"))
                    .andExpect(jsonPath("$.endTime").value("2027-01-12T11:00:00Z"))
                    .andReturn().getResponse().getHeader("Location");

            mvc.perform(get(location))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.technician.name").value("Ava"))
                    .andExpect(jsonPath("$.serviceBay.name").value("Bay 1"))
                    .andExpect(jsonPath("$.startTime").value("2027-01-12T10:00:00Z"));
            assertThat(data.confirmedAppointments(dealership)).isEqualTo(1);
        }

        @Test
        void allocatesOnlyATechnicianQualifiedForTheService() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            data.technician(dealership, "Chloe", GENERAL_SERVICE, EV_HIGH_VOLTAGE);

            book(dealership, data.customerWithVehicle(), EV_CHECK, "2027-01-12T10:00:00Z")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.technician.name").value("Chloe"))
                    .andExpect(jsonPath("$.endTime").value("2027-01-12T12:00:00Z"));
        }

        @Test
        void spreadsWorkToTheTechnicianWithTheFewestBookedMinutes() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.bay(dealership, "Bay 2");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            data.technician(dealership, "Ben", GENERAL_SERVICE);

            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T09:00:00Z")
                    .andExpect(jsonPath("$.technician.name").value("Ava"));
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T13:00:00Z")
                    .andExpect(jsonPath("$.technician.name").value("Ben"));
        }

        @Test
        void backToBackBookingsShareTheBayAndTheTechnician() throws Exception {
            UUID dealership = data.dealership();
            UUID bay = data.bay(dealership, "Bay 1");
            UUID ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
            data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                    tuesdayAt("10:00"), tuesdayAt("11:00"));

            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T11:00:00Z")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.serviceBay.name").value("Bay 1"))
                    .andExpect(jsonPath("$.technician.name").value("Ava"));
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T09:00:00Z")
                    .andExpect(status().isCreated());
        }

        @Test
        void acceptsAStartTimeWithAnyOffsetAndAnswersInUtc() throws Exception {
            UUID dealership = data.dealership("Europe/Berlin", LocalTime.of(7, 30), LocalTime.of(17, 0));
            data.bay(dealership, "Bay A");
            data.technician(dealership, "Lena", GENERAL_SERVICE);

            // 07:30 in Berlin is the first slot of the day; the request may use any offset.
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T07:30:00+01:00")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.startTime").value("2027-01-12T06:30:00Z"));
            // 06:15 UTC is 07:15 in Berlin: before opening.
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T06:15:00Z")
                    .andExpect(problem(422, "OUTSIDE_OPENING_HOURS"));
        }
    }

    @Nested
    class Conflicts {

        @Test
        void refusesWhenTheOnlyQualifiedTechnicianIsBusyAndOffersAlternatives() throws Exception {
            UUID dealership = data.dealership();
            UUID bay = data.bay(dealership, "Bay 1");
            data.bay(dealership, "Bay 2");
            UUID ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
            data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                    tuesdayAt("10:00"), tuesdayAt("11:00"));

            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(409, "SLOT_UNAVAILABLE"))
                    .andExpect(jsonPath("$.title").value("Slot unavailable"))
                    .andExpect(jsonPath("$.missingResources", containsInAnyOrder("QUALIFIED_TECHNICIAN")))
                    .andExpect(jsonPath("$.alternatives", hasSize(5)))
                    .andExpect(jsonPath("$.alternatives[0].startTime").value("2027-01-12T11:00:00Z"))
                    .andExpect(jsonPath("$.alternatives[0].endTime").value("2027-01-12T12:00:00Z"))
                    .andExpect(jsonPath("$.alternatives[4].startTime").value("2027-01-12T12:00:00Z"));
        }

        @Test
        void refusesWhenNoBayIsFreeForTheWholeJob() throws Exception {
            UUID dealership = data.dealership();
            UUID bay = data.bay(dealership, "Bay 1");
            UUID ava = data.technician(dealership, "Ava", GENERAL_SERVICE);
            data.technician(dealership, "Ben", GENERAL_SERVICE);
            data.insertConfirmedAppointment(dealership, data.customerWithVehicle(), ava, bay,
                    tuesdayAt("11:00"), tuesdayAt("12:00"));

            // 10:30 to 11:30 is free at the start but not for the whole hour.
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:30:00Z")
                    .andExpect(problem(409, "SLOT_UNAVAILABLE"))
                    .andExpect(jsonPath("$.missingResources", containsInAnyOrder("SERVICE_BAY")))
                    .andExpect(jsonPath("$.alternatives[0].startTime").value("2027-01-12T12:00:00Z"));
        }

        @Test
        void alternativesSkipTimesWhenTheVehicleIsBookedElsewhere() throws Exception {
            UUID riverside = data.dealership();
            UUID bay = data.bay(riverside, "Bay 1");
            UUID ava = data.technician(riverside, "Ava", GENERAL_SERVICE);
            data.insertConfirmedAppointment(riverside, data.customerWithVehicle(), ava, bay,
                    tuesdayAt("10:00"), tuesdayAt("11:00"));
            UUID harbourside = data.dealership();
            UUID bayA = data.bay(harbourside, "Bay A");
            UUID lena = data.technician(harbourside, "Lena", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();
            data.insertConfirmedAppointment(harbourside, alex, lena, bayA, tuesdayAt("11:00"), tuesdayAt("12:00"));

            // Riverside is free again from 11:00, but Alex's car is at Harbourside until noon.
            book(riverside, alex, OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(409, "SLOT_UNAVAILABLE"))
                    .andExpect(jsonPath("$.alternatives[0].startTime").value("2027-01-12T12:00:00Z"));
        }

        @Test
        void refusesASecondOverlappingBookingForTheSameVehicleAtAnyDealership() throws Exception {
            UUID riverside = data.dealership();
            data.bay(riverside, "Bay 1");
            data.bay(riverside, "Bay 2");
            data.technician(riverside, "Ava", GENERAL_SERVICE);
            data.technician(riverside, "Ben", GENERAL_SERVICE);
            UUID harbourside = data.dealership();
            data.bay(harbourside, "Bay A");
            data.technician(harbourside, "Lena", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();

            book(riverside, alex, OIL_CHANGE, "2027-01-12T10:00:00Z").andExpect(status().isCreated());

            book(riverside, alex, OIL_CHANGE, "2027-01-12T10:30:00Z")
                    .andExpect(problem(409, "VEHICLE_ALREADY_BOOKED"));
            book(harbourside, alex, OIL_CHANGE, "2027-01-12T10:45:00Z")
                    .andExpect(problem(409, "VEHICLE_ALREADY_BOOKED"));
            book(harbourside, alex, OIL_CHANGE, "2027-01-12T11:00:00Z")
                    .andExpect(status().isCreated());
        }
    }

    @Nested
    class Rules {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                "2027-01-11T08:00:00Z, START_TIME_IN_PAST",
                "2027-01-12T10:05:00Z, START_TIME_NOT_ALIGNED",
                "2027-01-12T17:30:00Z, OUTSIDE_OPENING_HOURS",
                "2027-01-16T10:00:00Z, OUTSIDE_OPENING_HOURS",
                "2027-04-13T10:00:00Z, BEYOND_BOOKING_HORIZON"
        })
        void refusesStartTimesThatBreakTheBookingRules(String startTime, String expectedCode) throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);

            book(dealership, data.customerWithVehicle(), OIL_CHANGE, startTime)
                    .andExpect(problem(422, expectedCode));
            assertThat(data.confirmedAppointments(dealership)).isZero();
        }

        @Test
        void refusesAVehicleThatBelongsToAnotherCustomer() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();
            CustomerVehicle sam = data.customerWithVehicle();

            book(dealership, new CustomerVehicle(alex.customerId(), sam.vehicleId()), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(422, "VEHICLE_NOT_OWNED_BY_CUSTOMER"));
        }

        @Test
        void refusesAServiceNoTechnicianThereIsQualifiedFor() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);

            book(dealership, data.customerWithVehicle(), EV_CHECK, "2027-01-12T10:00:00Z")
                    .andExpect(problem(422, "SERVICE_NOT_OFFERED"))
                    .andExpect(jsonPath("$.detail", containsString(EV_HIGH_VOLTAGE)));
        }

        @Test
        void reportsUnknownReferencesAsNotFound() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();

            book(UUID.randomUUID(), alex, OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.detail", containsString("Dealership")));
            book(dealership, alex, "NO_SUCH_SERVICE", "2027-01-12T10:00:00Z")
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.detail", containsString("Service type")));
            book(dealership, new CustomerVehicle(alex.customerId(), UUID.randomUUID()), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.detail", containsString("Vehicle")));
        }
    }

    @Nested
    class Validation {

        @Test
        void listsEveryMissingField() throws Exception {
            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(problem(400, "VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(
                            "dealershipId", "customerId", "vehicleId", "serviceTypeCode", "startTime")));
        }

        @Test
        void refusesAStartTimeWithoutAnOffset() throws Exception {
            String json = bookingJson(UUID.randomUUID(), data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00");

            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(problem(400, "VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.detail", containsString("offset")));
        }

        @Test
        void refusesNotesContainingANulCharacter() throws Exception {
            CustomerVehicle alex = data.customerWithVehicle();
            String json = """
                    {"dealershipId":"%s","customerId":"%s","vehicleId":"%s","serviceTypeCode":"%s",
                     "startTime":"2027-01-12T10:00:00Z","notes":"Keys at reception\\u0000"}
                    """.formatted(UUID.randomUUID(), alex.customerId(), alex.vehicleId(), OIL_CHANGE);

            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(problem(400, "VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("notes"));
        }

        @Test
        void refusesMalformedJson() throws Exception {
            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON).content("{\"dealershipId\":"))
                    .andExpect(problem(400, "VALIDATION_FAILED"));
        }

        @Test
        void refusesAnOverlongIdempotencyKey() throws Exception {
            String json = bookingJson(UUID.randomUUID(), data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z");

            mvc.perform(post("/api/v1/appointments").contentType(MediaType.APPLICATION_JSON).content(json)
                            .header(AppointmentController.IDEMPOTENCY_KEY_HEADER, "k".repeat(101)))
                    .andExpect(problem(400, "VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value(AppointmentController.IDEMPOTENCY_KEY_HEADER));
        }

        @Test
        void refusesAMalformedAppointmentId() throws Exception {
            mvc.perform(get("/api/v1/appointments/not-a-uuid"))
                    .andExpect(problem(400, "VALIDATION_FAILED"));
        }
    }

    @Nested
    class Idempotency {

        @Test
        void aRetryWithTheSameKeyReturnsTheOriginalAppointment() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            String json = bookingJson(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z");
            String key = "retry-" + UUID.randomUUID();

            String firstId = id(bookWithKey(json, key)
                    .andExpect(status().isCreated())
                    .andExpect(header().string(AppointmentController.REPLAYED_HEADER, "false")));
            String secondId = id(bookWithKey(json, key)
                    .andExpect(status().isCreated())
                    .andExpect(header().string(AppointmentController.REPLAYED_HEADER, "true"))
                    .andExpect(header().string("Location", endsWith(firstId))));

            assertThat(secondId).isEqualTo(firstId);
            assertThat(data.confirmedAppointments(dealership)).isEqualTo(1);
        }

        @Test
        void reusingAKeyForADifferentRequestIsRefused() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            CustomerVehicle alex = data.customerWithVehicle();
            String key = "reused-" + UUID.randomUUID();

            bookWithKey(bookingJson(dealership, alex, OIL_CHANGE, "2027-01-12T10:00:00Z"), key)
                    .andExpect(status().isCreated());
            bookWithKey(bookingJson(dealership, alex, OIL_CHANGE, "2027-01-12T14:00:00Z"), key)
                    .andExpect(problem(422, "IDEMPOTENCY_KEY_REUSED"));
            assertThat(data.confirmedAppointments(dealership)).isEqualTo(1);
        }
    }

    @Nested
    class Cancellation {

        @Test
        void cancellingFreesTheBayAndTheTechnicianAtOnce() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            String id = id(book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(status().isCreated()));
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(problem(409, "SLOT_UNAVAILABLE"));

            clock.setInstant(clock.instant().plusSeconds(3600));
            mvc.perform(post("/api/v1/appointments/{id}/cancel", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.updatedAt").value("2027-01-11T10:00:00Z"));

            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.serviceBay.name").value("Bay 1"))
                    .andExpect(jsonPath("$.technician.name").value("Ava"));
        }

        @Test
        void cancellingTwiceReturnsTheCancelledAppointmentUnchanged() throws Exception {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            String id = id(book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T10:00:00Z"));

            mvc.perform(post("/api/v1/appointments/{id}/cancel", id)).andExpect(status().isOk());
            clock.setInstant(clock.instant().plusSeconds(3600));
            mvc.perform(post("/api/v1/appointments/{id}/cancel", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.updatedAt").value("2027-01-11T09:00:00Z"));
        }

        @Test
        void unknownAppointmentsAreNotFound() throws Exception {
            UUID unknown = UUID.randomUUID();

            mvc.perform(get("/api/v1/appointments/{id}", unknown))
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"))
                    .andExpect(jsonPath("$.detail").value("Appointment " + unknown + " was not found."));
            mvc.perform(post("/api/v1/appointments/{id}/cancel", unknown))
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"));
        }
    }

    @Nested
    class DaySheet {

        @Test
        void listsTheDaysAppointmentsInStartOrderIncludingCancelledOnes() throws Exception {
            UUID dealership = data.dealership("Europe/London", LocalTime.of(8, 0), LocalTime.of(18, 0),
                    DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY);
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Ava", GENERAL_SERVICE);
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T14:00:00Z");
            String cancelled = id(book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-12T09:00:00Z"));
            book(dealership, data.customerWithVehicle(), OIL_CHANGE, "2027-01-13T09:00:00Z");
            mvc.perform(post("/api/v1/appointments/{id}/cancel", cancelled)).andExpect(status().isOk());

            mvc.perform(get("/api/v1/dealerships/{id}/appointments", dealership).param("date", "2027-01-12"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(2)))
                    .andExpect(jsonPath("$[0].startTime").value("2027-01-12T09:00:00Z"))
                    .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                    .andExpect(jsonPath("$[1].startTime").value("2027-01-12T14:00:00Z"))
                    .andExpect(jsonPath("$[1].status").value("CONFIRMED"))
                    .andExpect(jsonPath("$[1].technician.name").value("Ava"));
        }

        @Test
        void anUnknownDealershipIsNotFound() throws Exception {
            mvc.perform(get("/api/v1/dealerships/{id}/appointments", UUID.randomUUID()).param("date", "2027-01-12"))
                    .andExpect(problem(404, "RESOURCE_NOT_FOUND"));
        }
    }

    private ResultActions book(UUID dealershipId, CustomerVehicle vehicle, String serviceType, String startTime)
            throws Exception {
        return mvc.perform(post("/api/v1/appointments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(bookingJson(dealershipId, vehicle, serviceType, startTime)));
    }

    private ResultActions bookWithKey(String json, String idempotencyKey) throws Exception {
        return mvc.perform(post("/api/v1/appointments")
                .contentType(MediaType.APPLICATION_JSON)
                .header(AppointmentController.IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .content(json));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** An RFC 9457 problem with the given status and code, carrying the trace id support would search for. */
    static ResultMatcher problem(int status, String code) {
        List<ResultMatcher> matchers = List.of(
                status().is(status),
                content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON),
                jsonPath("$.status").value(status),
                jsonPath("$.code").value(code),
                jsonPath("$.traceId", not(emptyOrNullString())));
        return result -> {
            for (ResultMatcher matcher : matchers) {
                matcher.match(result);
            }
        };
    }
}
