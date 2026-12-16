package com.keyloop.assessment.scheduler.application;

import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static com.keyloop.assessment.testsupport.TestData.OIL_CHANGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import com.keyloop.assessment.scheduler.IntegrationTest;
import com.keyloop.assessment.scheduler.domain.Allocation;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.scheduler.domain.TimeSlot;
import com.keyloop.assessment.scheduler.domain.WorkshopSchedule;
import com.keyloop.assessment.testsupport.TestData.CustomerVehicle;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Stages races deterministically by pausing or interfering with the booking service right after it reads the
 * schedule.
 *
 * <p>Requests through the service queue on {@code BookingLocks}, so the rivals here write straight to the
 * database, as a replica still running an older version during a deploy or a manual fix would. The exclusion
 * constraints must reject the stale choice, and the service must retry from a fresh read.
 */
class BookingRaceRetryIntegrationTest extends IntegrationTest {

    private static final TimeSlot TEN_O_CLOCK = new TimeSlot(tuesdayAt("10:00"), tuesdayAt("11:00"));

    @MockitoSpyBean
    private WorkshopScheduleLoader scheduleLoader;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private MeterRegistry meterRegistry;

    private UUID dealership;

    @Test
    void aBookingThatLosesTheRaceIsRetriedAndGetsTheNextFreeResources() {
        workshopWith(2);
        rivalsTakeTheChosenResourcesOnTheFirst(1);
        double retriesBefore = retries();

        BookingResult result = bookingService.book(command(dealership, data.customerWithVehicle(), OIL_CHANGE,
                TEN_O_CLOCK.start()));

        assertThat(result.appointment().technician().name()).isEqualTo("Technician 2");
        assertThat(result.appointment().serviceBay().name()).isEqualTo("Bay 2");
        assertThat(retries() - retriesBefore).isEqualTo(1.0);
        assertThat(data.confirmedAppointments(dealership)).isEqualTo(2);
    }

    @Test
    void givesUpWithBookingContentionAfterTheConfiguredNumberOfAttempts() {
        workshopWith(4);
        rivalsTakeTheChosenResourcesOnTheFirst(3);
        CustomerVehicle alex = data.customerWithVehicle();
        double retriesBefore = retries();

        SchedulingException refused = catchThrowableOfType(SchedulingException.class,
                () -> bookingService.book(command(dealership, alex, OIL_CHANGE, TEN_O_CLOCK.start())));

        assertThat(refused.code()).isEqualTo(ErrorCode.BOOKING_CONTENTION);
        assertThat(refused).hasMessageContaining("Idempotency-Key");
        assertThat(retries() - retriesBefore).isEqualTo(2.0); // three attempts are two retries
        assertThat(data.confirmedAppointments(dealership)).isEqualTo(3); // the three rivals, not Alex
    }

    @Test
    void aClientRetryWithTheSameKeyWhileTheOriginalIsInFlightGetsTheOriginal() throws Exception {
        workshopWith(2);
        CountDownLatch originalMayFinish = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        // The original pauses holding its locks, as if slow enough for the client to time out and retry.
        doAnswer(invocation -> {
            if (reads.incrementAndGet() == 1 && !originalMayFinish.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The test never released the original request");
            }
            return invocation.callRealMethod();
        }).when(scheduleLoader).load(eq(dealership), any());
        CustomerVehicle alex = data.customerWithVehicle();
        BookAppointmentCommand request = new BookAppointmentCommand(dealership, alex.customerId(), alex.vehicleId(),
                OIL_CHANGE, TEN_O_CLOCK.start(), null, "client-retry-" + UUID.randomUUID());

        ExecutorService client = Executors.newFixedThreadPool(2);
        try {
            Future<BookingResult> original = client.submit(() -> bookingService.book(request));
            await().atMost(Duration.ofSeconds(10)).until(() -> reads.get() == 1);
            Future<BookingResult> retry = client.submit(() -> bookingService.book(request));
            // The retry queues for the workshop day instead of booking a second slot or being refused.
            await().atMost(Duration.ofSeconds(10)).until(this::bookingsWaitingForALock, waiting -> waiting > 0);
            originalMayFinish.countDown();

            BookingResult first = original.get(10, TimeUnit.SECONDS);
            BookingResult second = retry.get(10, TimeUnit.SECONDS);
            assertThat(first.replayed()).isFalse();
            assertThat(second.replayed()).isTrue();
            assertThat(second.appointment().id()).isEqualTo(first.appointment().id());
            assertThat(data.confirmedAppointments(dealership)).isEqualTo(1);
        } finally {
            originalMayFinish.countDown();
            client.shutdownNow();
        }
    }

    private void workshopWith(int size) {
        dealership = data.dealership();
        for (int i = 1; i <= size; i++) {
            data.bay(dealership, "Bay " + i);
            data.technician(dealership, "Technician " + i, GENERAL_SERVICE);
        }
    }

    /** For the first {@code rivals} reads, a rival commits the bay and technician that read would allocate. */
    private void rivalsTakeTheChosenResourcesOnTheFirst(int rivals) {
        AtomicInteger reads = new AtomicInteger();
        doAnswer(invocation -> {
            WorkshopSchedule schedule = (WorkshopSchedule) invocation.callRealMethod();
            TimeSlot period = invocation.getArgument(1);
            if (period.duration().compareTo(Duration.ofDays(1)) <= 0 && reads.incrementAndGet() <= rivals) {
                Allocation choice = schedule.allocate(TEN_O_CLOCK, GENERAL_SERVICE).orElseThrow();
                // A separate thread, so the rival commits in its own transaction, outside the service's.
                CompletableFuture.runAsync(() -> data.insertConfirmedAppointment(dealership, data.customerWithVehicle(),
                        choice.technician().id(), choice.serviceBay().id(), TEN_O_CLOCK.start(), TEN_O_CLOCK.end()))
                        .join();
            }
            return schedule;
        }).when(scheduleLoader).load(eq(dealership), any());
    }

    private int bookingsWaitingForALock() {
        Integer waiting = jdbc.queryForObject(
                "SELECT count(*)::int FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Integer.class);
        return waiting == null ? 0 : waiting;
    }

    private double retries() {
        return meterRegistry.get("scheduler.booking.conflict.retries").counter().count();
    }
}
