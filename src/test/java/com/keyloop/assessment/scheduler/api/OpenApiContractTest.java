package com.keyloop.assessment.scheduler.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.keyloop.assessment.scheduler.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps docs/openapi.json, the published contract for client teams, in step with the code. A change to the API
 * fails this test until the contract is regenerated on purpose: {@code ./mvnw test -Dtest=OpenApiContractTest
 * -DupdateContract=true}. The file is created on the first run if it does not exist.
 */
class OpenApiContractTest extends IntegrationTest {

    private static final Path CONTRACT = Path.of("docs", "openapi.json");
    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    @Test
    void theLiveApiMatchesThePublishedContract() throws Exception {
        String body = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode live = JSON.readTree(body);

        if (Boolean.getBoolean("updateContract") || Files.notExists(CONTRACT)) {
            Files.createDirectories(CONTRACT.getParent());
            Files.writeString(CONTRACT, JSON.writeValueAsString(live) + System.lineSeparator());
        }

        JsonNode published = JSON.readTree(Files.readString(CONTRACT));
        assertThat(live)
                .as("The API no longer matches %s. If the change is intended, regenerate it with "
                        + "-DupdateContract=true and review the diff.", CONTRACT)
                .isEqualTo(published);
    }
}
