package com.keyloop.assessment.scheduler.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.keyloop.assessment.testsupport.TestDatabase;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The demo seed data (db/demo) is not loaded by the other tests, so check it here, in a database of its own: it
 * must apply on top of the schema, re-apply cleanly (Flyway re-runs a repeatable migration whenever it changes),
 * and let every demo dealership offer every service in the catalogue.
 */
class DemoDataMigrationTest {

    private final String database = "demo_" + UUID.randomUUID().toString().replace("-", "");

    @BeforeEach
    void createDatabase() throws SQLException {
        execute(TestDatabase.jdbcUrl(), "CREATE DATABASE " + database);
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        execute(TestDatabase.jdbcUrl(), "DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
    }

    @Test
    void appliesOnTopOfTheSchemaAndCanBeReapplied() throws Exception {
        Flyway.configure()
                .dataSource(TestDatabase.jdbcUrl(database), TestDatabase.username(), "")
                .locations("classpath:db/migration", "classpath:db/demo")
                .load()
                .migrate();
        execute(TestDatabase.jdbcUrl(database), demoScript());

        try (Connection connection = connect(TestDatabase.jdbcUrl(database))) {
            assertThat(count(connection, "SELECT count(*) FROM dealership")).isEqualTo(2);
            assertThat(count(connection, "SELECT count(*) FROM service_bay")).isEqualTo(5);
            assertThat(count(connection, "SELECT count(*) FROM technician")).isEqualTo(6);
            assertThat(count(connection, "SELECT count(*) FROM service_type")).isEqualTo(6);
            assertThat(count(connection, "SELECT count(*) FROM vehicle")).isEqualTo(4);
            assertThat(count(connection, """
                    SELECT count(*)
                    FROM dealership d CROSS JOIN service_type s
                    WHERE NOT EXISTS (
                        SELECT 1 FROM technician t JOIN technician_skill k ON k.technician_id = t.id
                        WHERE t.dealership_id = d.id AND t.active AND k.skill = s.required_skill)
                    """)).as("dealership and service pairs with no qualified technician").isZero();
        }
    }

    private static String demoScript() throws IOException {
        try (InputStream script = DemoDataMigrationTest.class.getResourceAsStream("/db/demo/R__demo_data.sql")) {
            assertThat(script).isNotNull();
            return new String(script.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void execute(String url, String sql) throws SQLException {
        try (Connection connection = connect(url); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static Connection connect(String url) throws SQLException {
        return DriverManager.getConnection(url, TestDatabase.username(), "");
    }
}
