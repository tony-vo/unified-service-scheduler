package com.keyloop.assessment.scheduler.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.keyloop.assessment.scheduler.IntegrationTest;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The locks are held by the booking's own transaction, keyed so that only competing bookings wait. */
class BookingLocksIntegrationTest extends IntegrationTest {

    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 12);

    @Autowired
    private BookingLocks locks;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void onlyBookingsForTheSameWorkshopDayOrTheSameVehicleWait() {
        UUID riverside = UUID.randomUUID();
        UUID harbourside = UUID.randomUUID();
        UUID alexsCar = UUID.randomUUID();

        inTransaction(() -> {
            locks.lockForBooking(riverside, TUESDAY, alexsCar);

            assertThat(lockAvailableElsewhere(riverside, TUESDAY, UUID.randomUUID())).as("same workshop day").isFalse();
            assertThat(lockAvailableElsewhere(harbourside, TUESDAY, alexsCar)).as("same vehicle elsewhere").isFalse();
            assertThat(lockAvailableElsewhere(riverside, TUESDAY.plusDays(1), UUID.randomUUID())).as("next day").isTrue();
            assertThat(lockAvailableElsewhere(harbourside, TUESDAY, UUID.randomUUID())).as("other dealership").isTrue();
        });

        assertThat(lockAvailableElsewhere(riverside, TUESDAY, alexsCar)).as("after the transaction ends").isTrue();
    }

    /** Tries to take the locks from another connection, giving up after a short wait instead of queueing. */
    private boolean lockAvailableElsewhere(UUID dealership, LocalDate day, UUID vehicle) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                inTransaction(() -> {
                    jdbc.execute("SET LOCAL lock_timeout = '100ms'");
                    locks.lockForBooking(dealership, day, vehicle);
                });
                return true;
            } catch (RuntimeException failure) {
                if (PostgresErrors.sqlState(failure).filter(PostgresErrors.LOCK_NOT_AVAILABLE::equals).isPresent()) {
                    return false;
                }
                throw failure;
            }
        }).join();
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }
}
