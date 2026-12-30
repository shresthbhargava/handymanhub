package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Neither a worker nor a contractor (one crew) may be double-booked, including
 * when requests race and when multi-day bookings overlap.
 */
class BookingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired SkillRepository skillRepository;
    @Autowired WorkerRepository workerRepository;
    @Autowired ContractorRepository contractorRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    private Long skillId;
    private Long workerId;
    private String run;

    @BeforeEach
    void setUp() {
        run = UUID.randomUUID().toString().substring(0, 8);
        Skill skill = new Skill();
        skill.setName("Plumber-" + run);
        skill.setCategory("Plumbing");
        skillId = skillRepository.save(skill).getId();

        workerId = workerRepository.save(Worker.builder()
                .name("Suresh " + run)
                .phone("9" + Math.abs(run.hashCode() % 1_000_000_000))
                .pincode("462001")
                .dailyRate(new BigDecimal("600"))
                .available(true)
                .build()).getId();
    }

    @Test
    void overlappingMultiDayBookingIsRejected() {
        LocalDate day10 = LocalDate.now().plusDays(10);
        AuthResponseDto alice = register("alice");
        AuthResponseDto bob = register("bob");

        // Alice books days 10, 11, 12.
        assertEquals(HttpStatus.CREATED, book(alice, day10, 3).getStatusCode());

        // Bob tries day 11 — inside Alice's booking.
        ResponseEntity<String> clash = book(bob, day10.plusDays(1), 1);
        assertEquals(HttpStatus.BAD_REQUEST, clash.getStatusCode(), clash.getBody());

        // Bob starting on day 8 for 3 days (8, 9, 10) also overlaps.
        ResponseEntity<String> clash2 = book(bob, day10.minusDays(2), 3);
        assertEquals(HttpStatus.BAD_REQUEST, clash2.getStatusCode(), clash2.getBody());
    }

    @Test
    void adjacentBookingsDoNotOverlap() {
        LocalDate day20 = LocalDate.now().plusDays(20);
        AuthResponseDto alice = register("alice");
        AuthResponseDto bob = register("bob");

        assertEquals(HttpStatus.CREATED, book(alice, day20, 2).getStatusCode());   // 20, 21
        assertEquals(HttpStatus.CREATED, book(bob, day20.plusDays(2), 1).getStatusCode()); // 22
        assertEquals(HttpStatus.CREATED, book(bob, day20.minusDays(1), 1).getStatusCode()); // 19
    }

    @Test
    void concurrentRequestsForSameSlotProduceExactlyOneBooking() throws Exception {
        int callers = 8;
        LocalDate day = LocalDate.now().plusDays(30);
        List<AuthResponseDto> customers = new ArrayList<>();
        for (int i = 0; i < callers; i++) customers.add(register("racer" + i));

        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HttpStatusCode>> results = new ArrayList<>();
        for (AuthResponseDto c : customers) {
            results.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return book(c, day, 1).getStatusCode();
            }));
        }
        ready.await();
        go.countDown();

        int created = 0;
        for (Future<HttpStatusCode> f : results) {
            HttpStatusCode code = f.get(30, TimeUnit.SECONDS);
            if (code == HttpStatus.CREATED) created++;
            else assertEquals(HttpStatus.BAD_REQUEST, code);
        }
        pool.shutdown();

        assertEquals(1, created, "Worker was booked " + created + " times for the same day");
    }

    // ── contractors ──────────────────────────────────────────────

    @Test
    void anOverlappingContractorBookingIsRefused() {
        Long contractorId = contractor();
        LocalDate day10 = LocalDate.now().plusDays(10);
        AuthResponseDto alice = register("alice");
        AuthResponseDto bob = register("bob");

        assertEquals(HttpStatus.CREATED, bookContractor(alice, contractorId, day10, 3).getStatusCode());

        ResponseEntity<String> inside = bookContractor(bob, contractorId, day10.plusDays(2), 1);
        assertEquals(HttpStatus.CONFLICT, inside.getStatusCode(), inside.getBody());
        ResponseEntity<String> over = bookContractor(bob, contractorId, day10.minusDays(2), 3);
        assertEquals(HttpStatus.CONFLICT, over.getStatusCode(), over.getBody());

        // The days either side are free, as is another contractor.
        assertEquals(HttpStatus.CREATED,
                bookContractor(bob, contractorId, day10.plusDays(3), 1).getStatusCode());
        assertEquals(HttpStatus.CREATED,
                bookContractor(bob, contractorId, day10.minusDays(1), 1).getStatusCode());
        assertEquals(HttpStatus.CREATED, bookContractor(bob, contractor(), day10, 1).getStatusCode());
    }

    @Test
    void aCancelledContractorBookingDoesNotBlock() {
        Long contractorId = contractor();
        LocalDate day = LocalDate.now().plusDays(15);
        AuthResponseDto alice = register("alice");

        assertEquals(HttpStatus.CREATED, bookContractor(alice, contractorId, day, 1).getStatusCode());
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE contractor_id = ?", contractorId);

        assertEquals(HttpStatus.CREATED, bookContractor(alice, contractorId, day, 1).getStatusCode());
    }

    @Test
    void twoContractorBookingsMadeAtOnceLeaveOneRefused() throws Exception {
        Long contractorId = contractor();
        AuthResponseDto alice = register("alice");
        AuthResponseDto bob = register("bob");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                LocalDate day = LocalDate.now().plusDays(40 + round);
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<Integer>> results = new ArrayList<>();
                for (AuthResponseDto who : List.of(alice, bob)) {
                    results.add(pool.submit(() -> {
                        together.await();
                        return bookContractor(who, contractorId, day, 1).getStatusCode().value();
                    }));
                }
                List<Integer> codes = new ArrayList<>();
                for (Future<Integer> result : results) codes.add(result.get(30, TimeUnit.SECONDS));
                Collections.sort(codes);
                assertEquals(List.of(201, 409), codes, "round " + round);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // The same race, made certain: a booking made under the contractor's lock is
    // seen by the request that waited for it.
    @Test
    void aContractorBookingWaitsForTheContractorAndThenSeesTheOtherBooking() throws Exception {
        Long contractorId = contractor();
        LocalDate day = LocalDate.now().plusDays(60);
        AuthResponseDto alice = register("alice");
        AuthResponseDto bob = register("bob");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<ResponseEntity<String>> waiting =
                    new TransactionTemplate(transactionManager).execute(tx -> {
                        jdbc.queryForList("SELECT id FROM contractors WHERE id = ? FOR UPDATE", contractorId);
                        Future<ResponseEntity<String>> started =
                                pool.submit(() -> bookContractor(bob, contractorId, day, 1));
                        assertThrows(TimeoutException.class, () -> started.get(500, TimeUnit.MILLISECONDS),
                                "the booking did not wait for the contractor's row");
                        jdbc.update("INSERT INTO bookings (customer_id, contractor_id, skill_id, scheduled_date, "
                                        + "duration_days, status) VALUES (?, ?, ?, ?, 1, 'PENDING')",
                                alice.getCustomerId(), contractorId, skillId, day);
                        return started;
                    });
            ResponseEntity<String> refused = waiting.get(20, TimeUnit.SECONDS);
            assertEquals(HttpStatus.CONFLICT, refused.getStatusCode(), refused.getBody());
        } finally {
            pool.shutdownNow();
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private Long contractor() {
        return contractorRepository.save(Contractor.builder()
                .name("Crew " + run)
                .phone("6" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000)))
                .verified(true)
                .build()).getId();
    }

    private ResponseEntity<String> bookContractor(AuthResponseDto who, Long contractorId,
                                                  LocalDate date, int days) {
        return post(who, "contractorId", contractorId, date, days);
    }

    private ResponseEntity<String> book(AuthResponseDto who, LocalDate date, int days) {
        return post(who, "workerId", workerId, date, days);
    }

    private ResponseEntity<String> post(AuthResponseDto who, String whom, Long id, LocalDate date, int days) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", who.getCustomerId());
        body.put(whom, id);
        body.put("skillId", skillId);
        body.put("scheduledDate", date.toString());
        body.put("durationDays", days);
        body.put("address", "7 Arera Colony, Bhopal");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(who.getToken());
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange("/api/v1/bookings", HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }

    private AuthResponseDto register(String name) {
        Map<String, String> body = Map.of(
                "name", name, "email", name + "-" + run + "@example.com", "password", "StrongPass123!");
        ResponseEntity<AuthResponseDto> res =
                http.postForEntity("/api/v1/auth/register", body, AuthResponseDto.class);
        assertEquals(HttpStatus.CREATED, res.getStatusCode());
        return res.getBody();
    }
}
