package com.keyloop.assessment.scheduler.api;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.keyloop.assessment.scheduler.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReferenceDataApiIntegrationTest extends IntegrationTest {

    @Test
    void listsDealershipsWithTheirZoneAndLocalOpeningHours() throws Exception {
        UUID dealershipId = data.dealership();
        String self = "$[?(@.id == '" + dealershipId + "')]";

        mvc.perform(get("/api/v1/dealerships"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(self + ".timeZone").value("Europe/London"))
                .andExpect(jsonPath(self + ".openingHours[0].dayOfWeek").value("MONDAY"))
                .andExpect(jsonPath(self + ".openingHours[0].opensAt").value("08:00:00"))
                .andExpect(jsonPath(self + ".openingHours[0].closesAt").value("18:00:00"));
    }

    @Test
    void listsTheServiceCatalogue() throws Exception {
        mvc.perform(get("/api/v1/service-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", hasItem("TEST_OIL_CHANGE")))
                .andExpect(jsonPath("$[?(@.code == 'TEST_EV_CHECK')].durationMinutes").value(120))
                .andExpect(jsonPath("$[?(@.code == 'TEST_EV_CHECK')].requiredSkill").value("EV_HIGH_VOLTAGE"));
    }
}
