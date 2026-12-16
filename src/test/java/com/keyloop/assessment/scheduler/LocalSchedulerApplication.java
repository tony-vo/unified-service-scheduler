package com.keyloop.assessment.scheduler;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;

/**
 * Runs the service locally without Docker: {@code ./mvnw spring-boot:test-run}.
 *
 * <p>Starts PostgreSQL 18 from embedded binaries, with its data kept in {@code .local-postgres/} so bookings
 * survive restarts, then starts the application against it with the {@code local} profile (readable logs, demo
 * data). Delete {@code .local-postgres/} to start from a clean database.
 */
public final class LocalSchedulerApplication {

    private LocalSchedulerApplication() {
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.getInteger("local.postgres.port", 54320);
        EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                .setPort(port)
                .setDataDirectory(Path.of(".local-postgres"))
                .setCleanDataDirectory(false)
                .start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                postgres.close();
            } catch (IOException ignored) {
                // The JVM is exiting; nothing useful to do.
            }
        }));
        System.setProperty("spring.datasource.url", postgres.getJdbcUrl("postgres", "postgres"));
        System.setProperty("spring.datasource.username", "postgres");
        System.setProperty("spring.datasource.password", "");
        SpringApplication.from(SchedulerApplication::main).withAdditionalProfiles("local").run(args);
    }
}
