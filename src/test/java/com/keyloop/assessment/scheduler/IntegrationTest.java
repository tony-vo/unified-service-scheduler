package com.keyloop.assessment.scheduler;

import com.keyloop.assessment.scheduler.application.BookAppointmentCommand;
import com.keyloop.assessment.testsupport.MutableClock;
import com.keyloop.assessment.testsupport.TestClockConfig;
import com.keyloop.assessment.testsupport.TestData;
import com.keyloop.assessment.testsupport.TestDatabase;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base for tests that run the whole service (HTTP layer, transactions, Flyway schema) against a real PostgreSQL.
 * The Spring context is shared between test classes; the clock is reset before every test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    protected TestData data;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestDatabase::jdbcUrl);
        registry.add("spring.datasource.username", TestDatabase::username);
        registry.add("spring.datasource.password", () -> "");
    }

    @BeforeEach
    void resetClockAndFixtures() {
        clock.setInstant(TestClockConfig.NOW);
        data = new TestData(jdbc);
    }

    /** Tuesday 12 January 2027 at a UTC time such as "10:00" (UTC is London time in January). */
    protected static Instant tuesdayAt(String time) {
        return Instant.parse("2027-01-12T" + time + ":00Z");
    }

    protected static String bookingJson(UUID dealershipId, TestData.CustomerVehicle vehicle, String serviceTypeCode,
                                        String startTime) {
        return """
                {"dealershipId":"%s","customerId":"%s","vehicleId":"%s","serviceTypeCode":"%s","startTime":"%s"}
                """.formatted(dealershipId, vehicle.customerId(), vehicle.vehicleId(), serviceTypeCode, startTime);
    }

    protected static BookAppointmentCommand command(UUID dealershipId, TestData.CustomerVehicle vehicle,
                                                    String serviceTypeCode, Instant start) {
        return new BookAppointmentCommand(dealershipId, vehicle.customerId(), vehicle.vehicleId(), serviceTypeCode,
                start, null, null);
    }
}
