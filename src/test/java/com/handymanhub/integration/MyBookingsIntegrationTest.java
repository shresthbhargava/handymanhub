package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestCustomer;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A worker sees and moves only their own bookings, and only PENDING → CONFIRMED
 * or CANCELLED, CONFIRMED → IN_PROGRESS (from the scheduled date) and
 * IN_PROGRESS → COMPLETED.
 */
class MyBookingsIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final List<String> STATUSES =
            List.of("PENDING", "CONFIRMED", "IN_PROGRESS", "COMPLETED", "CANCELLED");

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired SkillRepository skills;
    @Autowired ContractorRepository contractors;
    @Autowired PlatformTransactionManager transactionManager;

    private TestStaff admin;
    private TestCustomer customer;
    private TestWorker worker;
    private Long skillId;
    private LocalDate today;
    // Each booking takes its own day, so that no two of a worker's clash.
    private int nextDay;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        // The JDK client: the default one cannot send PATCH.
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        worker = fixtures.worker(null);
        Skill skill = new Skill();
        skill.setName("My-bookings skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skillId = skills.save(skill).getId();
        today = LocalDate.now(clock.withZone(INDIA));
        nextDay = 1;
    }

    // ── list ─────────────────────────────────────────────────────

    @Test
    void aWorkerListsOnlyTheirOwnBookings() throws Exception {
        long mine = book(worker);
        long later = book(worker);
        TestWorker other = fixtures.worker(null);
        long theirs = book(other);
        long contractorBooking = bookContractor();

        ResponseEntity<String> response = send(HttpMethod.GET, "/api/v1/me/bookings", worker.token(), null);

        assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
        JsonNode list = json.readTree(response.getBody());
        List<Long> ids = new ArrayList<>();
        list.forEach(each -> ids.add(each.get("id").asLong()));
        // The latest scheduled first.
        assertEquals(List.of(later, mine), ids);
        assertFalse(ids.contains(theirs));
        assertFalse(ids.contains(contractorBooking));
        JsonNode first = list.get(1);
        assertEquals("Test Customer", first.get("customerName").asText());
        assertEquals("7 Arera Colony, Bhopal", first.get("address").asText());
        assertEquals("PENDING", first.get("status").asText());
        assertEquals(today.plusDays(1).toString(), first.get("scheduledDate").asText());
    }

    // The phone keeps this list: it holds only what the screen shows.
    @Test
    void theListHoldsNothingItNeedNotAndNoAddressOnceTheJobIsOver() throws Exception {
        Map<String, Long> ids = new LinkedHashMap<>();
        for (String status : STATUSES) {
            long id = book(worker);
            jdbc.update("UPDATE bookings SET status = ?, notes = 'Ring twice' WHERE id = ?", status, id);
            ids.put(status, id);
        }

        ResponseEntity<String> response = send(HttpMethod.GET, "/api/v1/me/bookings", worker.token(), null);

        Map<Long, JsonNode> listed = new HashMap<>();
        json.readTree(response.getBody()).forEach(each -> listed.put(each.get("id").asLong(), each));
        ids.forEach((status, id) -> {
            JsonNode booking = listed.get(id);
            Set<String> fields = new HashSet<>();
            booking.fieldNames().forEachRemaining(fields::add);
            assertEquals(Set.of("id", "customerName", "skillName", "scheduledDate", "durationDays",
                    "address", "notes", "status", "quotedDailyRate", "quotedTotal"), fields, status);
            boolean over = status.equals("COMPLETED") || status.equals("CANCELLED");
            assertEquals(over, booking.get("address").isNull(), status);
            assertEquals(over, booking.get("notes").isNull(), status);
        });
    }

    @Test
    void theAnswerToAMoveIsAsMinimalAsTheList() throws Exception {
        long id = book(worker);

        JsonNode declined = json.readTree(move(worker.token(), id, "CANCELLED").getBody());

        assertFalse(declined.has("customerId"));
        assertTrue(declined.get("address").isNull());
    }

    // A finished job stays listed for 30 days from when it ended, on the server's clock.
    @Test
    void aJobEndedOverThirtyDaysAgoIsLeftOut() throws Exception {
        long completed = bookOn(worker, today);
        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) {
            move(worker.token(), completed, next);
        }
        long declined = book(worker);
        move(worker.token(), declined, "CANCELLED");
        long cancelledByCustomer = book(worker);
        cancel(cancelledByCustomer);
        long open = book(worker);
        Instant ended = clock.instant();

        clock.set(ended.plus(30, ChronoUnit.DAYS));
        assertEquals(Set.of(completed, declined, cancelledByCustomer, open), listedIds());

        clock.set(ended.plus(30, ChronoUnit.DAYS).plusSeconds(1));
        assertEquals(Set.of(open), listedIds());
    }

    // Jobs that ended before the time was recorded count from their scheduled date.
    @Test
    void aFinishedJobWithNoRecordedEndCountsFromItsScheduledDate() throws Exception {
        long recent = bookOn(worker, today.plusDays(1));
        long old = bookOn(worker, today.plusDays(2));
        jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", recent);
        jdbc.update("UPDATE bookings SET status = 'CANCELLED', scheduled_date = ? WHERE id = ?",
                today.minusDays(31), old);

        assertEquals(Set.of(recent), listedIds());
    }

    @Test
    void theCompletionTimeIsKeptToTheMicrosecond() {
        long id = bookOn(worker, today);
        move(worker.token(), id, "CONFIRMED");
        move(worker.token(), id, "IN_PROGRESS");
        Instant micros = clock.instant().truncatedTo(ChronoUnit.MICROS);
        clock.set(micros.plusNanos(789));

        move(worker.token(), id, "COMPLETED");

        assertEquals(micros, completedAt(id));
    }

    private Set<Long> listedIds() throws Exception {
        Set<Long> ids = new HashSet<>();
        json.readTree(send(HttpMethod.GET, "/api/v1/me/bookings", worker.token(), null).getBody())
                .forEach(each -> ids.add(each.get("id").asLong()));
        return ids;
    }

    @Test
    void onlyAWorkerUsesTheMeEndpoints() {
        long id = book(worker);

        for (String token : List.of(customer.token(), admin.token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token())) {
            assertEquals(HttpStatus.FORBIDDEN,
                    send(HttpMethod.GET, "/api/v1/me/bookings", token, null).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, move(token, id, "CONFIRMED").getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED,
                send(HttpMethod.GET, "/api/v1/me/bookings", null, null).getStatusCode());
        assertEquals("PENDING", statusOf(id));
    }

    // The general booking endpoints give a worker nothing: not even on their own job.
    @Test
    void aWorkerMovesNothingThroughTheCustomerEndpoints() {
        long id = book(worker);

        assertEquals(HttpStatus.FORBIDDEN,
                send(HttpMethod.GET, "/api/v1/bookings/" + id, worker.token(), null).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PATCH,
                "/api/v1/bookings/" + id + "/status?status=CONFIRMED", worker.token(), null).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PATCH,
                "/api/v1/bookings/" + id + "/cancel", worker.token(), null).getStatusCode());
        assertEquals("PENDING", statusOf(id));
    }

    // ── whose ────────────────────────────────────────────────────

    @Test
    void aWorkerCannotMoveAnyoneElsesBooking() {
        TestWorker other = fixtures.worker(null);
        long theirs = book(other);
        long contractorBooking = bookContractor();

        for (long id : new long[]{theirs, contractorBooking}) {
            assertEquals(HttpStatus.FORBIDDEN, move(worker.token(), id, "CONFIRMED").getStatusCode());
            assertEquals("PENDING", statusOf(id));
        }
        assertEquals(HttpStatus.NOT_FOUND, move(worker.token(), 999_999_999L, "CONFIRMED").getStatusCode());
    }

    // Refused without taking the row lock, so no one can hold up another's booking.
    @Test
    void anotherWorkersBookingIsRefusedWithoutWaitingForItsLock() throws Exception {
        long theirs = book(fixtures.worker(null));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                jdbc.queryForList("SELECT id FROM bookings WHERE id = ? FOR UPDATE", theirs);
                Future<Integer> refused = pool.submit(
                        () -> move(worker.token(), theirs, "CONFIRMED").getStatusCode().value());
                try {
                    assertEquals(403, refused.get(5, TimeUnit.SECONDS));
                } catch (InterruptedException | ExecutionException | TimeoutException e) {
                    throw new AssertionError("waited for another worker's booking", e);
                }
            });
        } finally {
            pool.shutdownNow();
        }
    }

    // ── transitions ──────────────────────────────────────────────

    @Test
    void acceptStartAndCompleteSetTheCompletionTimeOnlyAtTheEnd() throws Exception {
        long id = bookOn(worker, today);

        for (String next : List.of("CONFIRMED", "IN_PROGRESS")) {
            ResponseEntity<String> moved = move(worker.token(), id, next);
            assertEquals(HttpStatus.OK, moved.getStatusCode(), moved.getBody());
            assertEquals(next, json.readTree(moved.getBody()).get("status").asText());
            assertNull(completedAt(id), next);
        }
        Instant done = clock.instant().plusSeconds(90);
        clock.set(done);
        assertEquals(HttpStatus.OK, move(worker.token(), id, "COMPLETED").getStatusCode());

        assertEquals("COMPLETED", statusOf(id));
        assertEquals(done, completedAt(id));
    }

    @Test
    void anAdminsCompletionSetsTheCompletionTimeToo() {
        long id = bookOn(worker, today);
        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) {
            assertEquals(HttpStatus.OK, send(HttpMethod.PATCH, "/api/v1/bookings/" + id + "/status?status=" + next,
                    admin.token(), null).getStatusCode());
        }
        assertEquals(clock.instant(), completedAt(id));
    }

    @Test
    void aPendingBookingCanBeDeclined() {
        long id = book(worker);

        assertEquals(HttpStatus.OK, move(worker.token(), id, "CANCELLED").getStatusCode());

        assertEquals("CANCELLED", statusOf(id));
        assertNull(completedAt(id));
    }

    // Asking again for the status a booking already has is a repeat, not a move
    // (see the double-tap tests below). A booking cancelled by no one known is not
    // the worker's decline, so CANCELLED > CANCELLED stays refused here.
    @Test
    void everyOtherTransitionIsRefused() {
        Set<String> allowed = Set.of("PENDING>CONFIRMED", "PENDING>CANCELLED",
                "CONFIRMED>IN_PROGRESS", "IN_PROGRESS>COMPLETED",
                "CONFIRMED>CONFIRMED", "IN_PROGRESS>IN_PROGRESS", "COMPLETED>COMPLETED");
        long id = bookOn(worker, today);

        for (String from : STATUSES) {
            for (String next : STATUSES) {
                jdbc.update("UPDATE bookings SET status = ?, cancelled_by = NULL WHERE id = ?", from, id);
                ResponseEntity<String> response = move(worker.token(), id, next);
                String step = from + ">" + next;
                if (allowed.contains(step)) {
                    assertEquals(HttpStatus.OK, response.getStatusCode(), step + " " + response.getBody());
                } else {
                    assertEquals(HttpStatus.CONFLICT, response.getStatusCode(), step + " " + response.getBody());
                    assertEquals(from, statusOf(id), step);
                }
            }
        }
    }

    @Test
    void aJobCannotStartBeforeItsScheduledDate() {
        long id = bookOn(worker, today.plusDays(2));
        assertEquals(HttpStatus.OK, move(worker.token(), id, "CONFIRMED").getStatusCode());

        // 23:59 in India on the day before.
        clock.set(today.plusDays(2).atStartOfDay(INDIA).toInstant().minusSeconds(60));
        ResponseEntity<String> early = move(worker.token(), id, "IN_PROGRESS");
        assertEquals(HttpStatus.CONFLICT, early.getStatusCode(), early.getBody());
        assertEquals("CONFIRMED", statusOf(id));

        // 00:00 in India on the day: still the day before in UTC.
        clock.set(today.plusDays(2).atStartOfDay(INDIA).toInstant());
        assertEquals(HttpStatus.OK, move(worker.token(), id, "IN_PROGRESS").getStatusCode());
    }

    @Test
    void theNextStatusIsRequired() {
        long id = book(worker);

        for (Object body : List.of(Map.of(), Map.of("next", "NONSENSE"))) {
            assertEquals(HttpStatus.BAD_REQUEST,
                    send(HttpMethod.POST, "/api/v1/me/bookings/" + id + "/status", worker.token(), body)
                            .getStatusCode(), body.toString());
        }
        assertEquals("PENDING", statusOf(id));
    }

    // ── who cancelled ────────────────────────────────────────────

    @Test
    void aDeclineIsRecordedAsTheWorkersAndACancelAsTheCustomersOrAdmins() throws Exception {
        long declined = book(worker);
        long cancelled = book(worker);
        long byAdmin = book(worker);

        move(worker.token(), declined, "CANCELLED");
        cancel(cancelled);
        send(HttpMethod.PATCH, "/api/v1/bookings/" + byAdmin + "/cancel", admin.token(), null);

        assertEquals("WORKER", cancelledBy(declined));
        assertEquals("CUSTOMER", cancelledBy(cancelled));
        assertEquals("ADMIN", cancelledBy(byAdmin));
        // The customer sees who it was.
        JsonNode mine = json.readTree(send(HttpMethod.GET, "/api/v1/bookings/" + declined, customer.token(), null)
                .getBody());
        assertEquals("CANCELLED", mine.get("status").asText());
        assertEquals("WORKER", mine.get("cancelledBy").asText());
        assertTrue(json.readTree(send(HttpMethod.GET, "/api/v1/bookings/" + book(worker), customer.token(), null)
                .getBody()).get("cancelledBy").isNull());
    }

    // ── double taps ──────────────────────────────────────────────

    @Test
    void aSecondTapOfTheSameStepAnswersTheSameAndChangesNothing() throws Exception {
        long id = bookOn(worker, today);

        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) {
            ResponseEntity<String> first = move(worker.token(), id, next);
            Instant firstCompleted = completedAt(id);
            clock.set(clock.instant().plusSeconds(60));
            ResponseEntity<String> again = move(worker.token(), id, next);

            assertEquals(HttpStatus.OK, first.getStatusCode(), next);
            assertEquals(HttpStatus.OK, again.getStatusCode(), next + " " + again.getBody());
            assertEquals(json.readTree(first.getBody()), json.readTree(again.getBody()), next);
            assertEquals(next, statusOf(id));
            assertEquals(firstCompleted, completedAt(id), next);
        }
    }

    @Test
    void aSecondDeclineIsARepeatButDecliningACustomersCancelIsNot() {
        long declined = book(worker);
        assertEquals(HttpStatus.OK, move(worker.token(), declined, "CANCELLED").getStatusCode());
        assertEquals(HttpStatus.OK, move(worker.token(), declined, "CANCELLED").getStatusCode());
        assertEquals("WORKER", cancelledBy(declined));

        long cancelled = book(worker);
        cancel(cancelled);
        assertEquals(HttpStatus.CONFLICT, move(worker.token(), cancelled, "CANCELLED").getStatusCode());
        assertEquals("CUSTOMER", cancelledBy(cancelled));
    }

    @Test
    void aCustomersSecondCancelIsARepeatButNotOverAWorkersDecline() {
        long id = book(worker);
        assertEquals(HttpStatus.OK, cancel(id).getStatusCode());
        assertEquals(HttpStatus.OK, cancel(id).getStatusCode());
        assertEquals("CUSTOMER", cancelledBy(id));

        long declined = book(worker);
        move(worker.token(), declined, "CANCELLED");
        assertEquals(HttpStatus.CONFLICT, cancel(declined).getStatusCode());
        assertEquals("WORKER", cancelledBy(declined));
    }

    // ── races ────────────────────────────────────────────────────

    @Test
    void twoAcceptsAtOnceBothSucceedAndConfirmOnce() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long id = book(worker);
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<ResponseEntity<String>>> accepts = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    accepts.add(pool.submit(() -> {
                        together.await();
                        return move(worker.token(), id, "CONFIRMED");
                    }));
                }
                for (Future<ResponseEntity<String>> accept : accepts) {
                    ResponseEntity<String> answer = accept.get(30, TimeUnit.SECONDS);
                    assertEquals(HttpStatus.OK, answer.getStatusCode(), "round " + round + ": " + answer.getBody());
                    assertEquals("CONFIRMED", json.readTree(answer.getBody()).get("status").asText());
                }
                assertEquals("CONFIRMED", statusOf(id));
                assertNull(cancelledBy(id));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // The customer may cancel a CONFIRMED booking, so an accept that wins is then
    // cancelled; one that loses finds it cancelled and is a 409. Either way the
    // booking ends cancelled by the customer.
    @Test
    void anAcceptRacingACustomersCancelEndsCancelledByTheCustomer() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long id = book(worker);
                CyclicBarrier together = new CyclicBarrier(2);
                Future<Integer> accept = pool.submit(() -> {
                    together.await();
                    return move(worker.token(), id, "CONFIRMED").getStatusCode().value();
                });
                Future<Integer> cancel = pool.submit(() -> {
                    together.await();
                    return cancel(id).getStatusCode().value();
                });

                int accepted = accept.get(30, TimeUnit.SECONDS);
                int cancelled = cancel.get(30, TimeUnit.SECONDS);

                String outcome = "round " + round + ": accept " + accepted + ", cancel " + cancelled;
                assertEquals(200, cancelled, outcome);
                assertTrue(accepted == 200 || accepted == 409, outcome);
                assertEquals("CANCELLED", statusOf(id), outcome);
                assertEquals("CUSTOMER", cancelledBy(id), outcome);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anAcceptWaitsForACustomersCancelAndThenIsRefused() throws Exception {
        long id = book(worker);

        int result = whileTheBookingIsLocked(id, "CANCELLED",
                () -> move(worker.token(), id, "CONFIRMED").getStatusCode().value());

        assertEquals(409, result);
        assertEquals("CANCELLED", statusOf(id));
    }

    @Test
    void aWorkersStartWaitsForACustomersCancelAndThenIsRefused() throws Exception {
        long id = confirmedToday();

        int result = whileTheBookingIsLocked(id, "CANCELLED",
                () -> move(worker.token(), id, "IN_PROGRESS").getStatusCode().value());

        assertEquals(409, result);
        assertEquals("CANCELLED", statusOf(id));
    }

    @Test
    void aCustomersCancelWaitsForAWorkersStartAndThenIsRefused() throws Exception {
        long id = confirmedToday();

        int result = whileTheBookingIsLocked(id, "IN_PROGRESS",
                () -> cancel(id).getStatusCode().value());

        assertEquals(409, result);
        assertEquals("IN_PROGRESS", statusOf(id));
    }

    @Test
    void aStatusChangeWaitsForTheBookingAndThenSeesItsState() throws Exception {
        long id = confirmedToday();

        int result = whileTheBookingIsLocked(id, "CANCELLED", () -> send(HttpMethod.PATCH,
                "/api/v1/bookings/" + id + "/status?status=IN_PROGRESS", admin.token(), null)
                .getStatusCode().value());

        assertEquals(400, result);
        assertEquals("CANCELLED", statusOf(id));
    }

    @Test
    void aCustomerCancellingWhileTheWorkerStartsLetsExactlyOneWin() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                long id = confirmedToday();
                CyclicBarrier together = new CyclicBarrier(2);
                Future<Integer> start = pool.submit(() -> {
                    together.await();
                    return move(worker.token(), id, "IN_PROGRESS").getStatusCode().value();
                });
                Future<Integer> cancel = pool.submit(() -> {
                    together.await();
                    return cancel(id).getStatusCode().value();
                });

                int started = start.get(30, TimeUnit.SECONDS);
                int cancelled = cancel.get(30, TimeUnit.SECONDS);

                String outcome = "round " + round + ": start " + started + ", cancel " + cancelled;
                if (started == 200) {
                    assertEquals(409, cancelled, outcome);
                    assertEquals("IN_PROGRESS", statusOf(id), outcome);
                } else {
                    assertEquals(409, started, outcome);
                    assertEquals(200, cancelled, outcome);
                    assertEquals("CANCELLED", statusOf(id), outcome);
                }
                // Out of the way of the next round, which books the same day.
                jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", id);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    /**
     * Holds the booking's row lock, starts the request, checks that it waits, sets
     * the status as the lock's holder would, commits, and returns the request's answer.
     */
    private int whileTheBookingIsLocked(long id, String status, Callable<Integer> request) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> waiting = new TransactionTemplate(transactionManager).execute(tx -> {
                jdbc.queryForList("SELECT id FROM bookings WHERE id = ? FOR UPDATE", id);
                Future<Integer> started = pool.submit(request);
                assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                        "the request did not wait for the booking's row");
                jdbc.update("UPDATE bookings SET status = ? WHERE id = ?", status, id);
                return started;
            });
            return waiting.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private long confirmedToday() {
        long id = bookOn(worker, today);
        jdbc.update("UPDATE bookings SET status = 'CONFIRMED' WHERE id = ?", id);
        return id;
    }

    private long book(TestWorker who) {
        return bookOn(who, today.plusDays(nextDay++));
    }

    // As on a real deployment today: an admin creates the booking for the customer.
    private long bookOn(TestWorker who, LocalDate date) {
        return create(Map.of("workerId", who.workerListingId()), date);
    }

    private long bookContractor() {
        Contractor contractor = contractors.save(Contractor.builder()
                .name("Crew").phone("6" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000)))
                .verified(true).build());
        return create(Map.of("contractorId", contractor.getId()), today.plusDays(nextDay++));
    }

    private long create(Map<String, Object> whom, LocalDate date) {
        Map<String, Object> body = new LinkedHashMap<>(whom);
        body.put("customerId", customer.customerId());
        body.put("skillId", skillId);
        body.put("scheduledDate", date.toString());
        body.put("address", "7 Arera Colony, Bhopal");
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", admin.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        try {
            return json.readTree(created.getBody()).get("id").asLong();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private ResponseEntity<String> move(String token, long id, String next) {
        return send(HttpMethod.POST, "/api/v1/me/bookings/" + id + "/status", token, Map.of("next", next));
    }

    private ResponseEntity<String> cancel(long id) {
        return send(HttpMethod.PATCH, "/api/v1/bookings/" + id + "/cancel", customer.token(), null);
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, id);
    }

    private String cancelledBy(long id) {
        return jdbc.queryForObject("SELECT cancelled_by FROM bookings WHERE id = ?", String.class, id);
    }

    private Instant completedAt(long id) {
        return jdbc.queryForObject("SELECT completed_at FROM bookings WHERE id = ?",
                (row, n) -> row.getTimestamp(1) == null ? null : row.getTimestamp(1).toInstant(), id);
    }
}
