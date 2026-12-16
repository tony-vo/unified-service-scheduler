package com.keyloop.assessment.scheduler.application;

import static com.keyloop.assessment.testsupport.TestData.GENERAL_SERVICE;
import static com.keyloop.assessment.testsupport.TestData.OIL_CHANGE;
import static org.assertj.core.api.Assertions.assertThat;

import com.keyloop.assessment.scheduler.IntegrationTest;
import com.keyloop.assessment.scheduler.domain.ErrorCode;
import com.keyloop.assessment.scheduler.domain.SchedulingException;
import com.keyloop.assessment.testsupport.TestData.CustomerVehicle;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Many customers ask for the same slot at the same moment. Whatever the interleaving, the workshop is never
 * overbooked, free capacity is never refused, and every request gets a definite answer: a booking or a refusal
 * with a code, never an unexpected error.
 */
class ConcurrentBookingIntegrationTest extends IntegrationTest {

    private static final int REQUESTS = 12;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void twoBaysAndTwoTechniciansTakeExactlyTwoOfTwelveSimultaneousBookings() throws Exception {
        UUID dealership = data.dealership();
        data.bay(dealership, "Bay 1");
        data.bay(dealership, "Bay 2");
        data.technician(dealership, "Ava", GENERAL_SERVICE);
        data.technician(dealership, "Ben", GENERAL_SERVICE);
        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            CustomerVehicle customer = data.customerWithVehicle();
            requests.add(() -> bookingService.book(command(dealership, customer, OIL_CHANGE, tuesdayAt("10:00"))));
        }

        List<Object> outcomes = runTogether(requests);

        List<BookingResult> confirmed = confirmed(outcomes);
        assertThat(confirmed).hasSize(2);
        assertThat(confirmed).extracting(result -> result.appointment().technician().name())
                .containsExactlyInAnyOrder("Ava", "Ben");
        assertThat(confirmed).extracting(result -> result.appointment().serviceBay().name())
                .containsExactlyInAnyOrder("Bay 1", "Bay 2");
        assertThat(refusalCodes(outcomes)).isEqualTo(Map.of(ErrorCode.SLOT_UNAVAILABLE, (long) REQUESTS - 2));
        assertThat(data.confirmedAppointments(dealership)).isEqualTo(2);
    }

    @Test
    void sixSimultaneousCustomersAllGetOneOfSixFreeBaysWithoutRetrying() throws Exception {
        UUID dealership = data.dealership();
        for (int i = 1; i <= 6; i++) {
            data.bay(dealership, "Bay " + i);
            data.technician(dealership, "Technician " + i, GENERAL_SERVICE);
        }
        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            CustomerVehicle customer = data.customerWithVehicle();
            requests.add(() -> bookingService.book(command(dealership, customer, OIL_CHANGE, tuesdayAt("10:00"))));
        }

        double retriesBefore = retries();

        List<Object> outcomes = runTogether(requests);

        // Racing, every request would choose Bay 1 from the same read and all but one would have to retry.
        // Queueing on the workshop day, each one reads the bookings before it and none collide.
        List<BookingResult> confirmed = confirmed(outcomes);
        assertThat(refusalCodes(outcomes)).isEmpty();
        assertThat(retries() - retriesBefore).isZero();
        assertThat(confirmed).extracting(result -> result.appointment().serviceBay().name())
                .containsExactlyInAnyOrder("Bay 1", "Bay 2", "Bay 3", "Bay 4", "Bay 5", "Bay 6");
        assertThat(confirmed).extracting(result -> result.appointment().technician().name()).doesNotHaveDuplicates();
        assertThat(data.confirmedAppointments(dealership)).isEqualTo(6);
    }

    @Test
    void oneVehicleRequestedEightTimesAtOnceIsBookedOnce() throws Exception {
        UUID dealership = data.dealership();
        for (int i = 1; i <= 4; i++) {
            data.bay(dealership, "Bay " + i);
            data.technician(dealership, "Technician " + i, GENERAL_SERVICE);
        }
        CustomerVehicle alex = data.customerWithVehicle();

        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            requests.add(() -> bookingService.book(command(dealership, alex, OIL_CHANGE, tuesdayAt("10:00"))));
        }
        List<Object> outcomes = runTogether(requests);

        assertThat(confirmed(outcomes)).hasSize(1);
        assertThat(refusalCodes(outcomes)).isEqualTo(Map.of(ErrorCode.VEHICLE_ALREADY_BOOKED, 7L));
        assertThat(data.confirmedAppointments(dealership)).isEqualTo(1);
    }

    @Test
    void oneVehicleRequestedAtFourDealershipsAtOnceIsBookedOnce() throws Exception {
        CustomerVehicle alex = data.customerWithVehicle();
        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            UUID dealership = data.dealership();
            data.bay(dealership, "Bay 1");
            data.technician(dealership, "Technician 1", GENERAL_SERVICE);
            requests.add(() -> bookingService.book(command(dealership, alex, OIL_CHANGE, tuesdayAt("10:00"))));
        }
        double retriesBefore = retries();

        List<Object> outcomes = runTogether(requests);

        // Different workshops, so only the vehicle lock stands between these requests.
        assertThat(confirmed(outcomes)).hasSize(1);
        assertThat(refusalCodes(outcomes)).isEqualTo(Map.of(ErrorCode.VEHICLE_ALREADY_BOOKED, 3L));
        assertThat(retries() - retriesBefore).isZero();
    }

    /**
     * Starts every request at the same instant and returns each result or the refusal it threw. Fails the test if
     * any request ends any other way, such as a deadlock that would reach the client as a 500.
     */
    private static List<Object> runTogether(List<Callable<Object>> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch ready = new CountDownLatch(requests.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> request : requests) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return request.call();
                    } catch (Exception failure) {
                        return failure;
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(outcomes).allSatisfy(outcome ->
                    assertThat(outcome).isInstanceOfAny(BookingResult.class, SchedulingException.class));
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private double retries() {
        return meterRegistry.get("scheduler.booking.conflict.retries").counter().count();
    }

    private static List<BookingResult> confirmed(List<Object> outcomes) {
        return outcomes.stream().filter(BookingResult.class::isInstance).map(BookingResult.class::cast).toList();
    }

    private static Map<ErrorCode, Long> refusalCodes(List<Object> outcomes) {
        return outcomes.stream()
                .filter(SchedulingException.class::isInstance)
                .map(outcome -> ((SchedulingException) outcome).code())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }
}
