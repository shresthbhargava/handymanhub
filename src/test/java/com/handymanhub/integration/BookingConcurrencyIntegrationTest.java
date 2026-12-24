package com.handymanhub.integration;

import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A worker must never be double-booked, including when requests race and when
 * multi-day bookings overlap.
 */
class BookingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired SkillRepository skillRepository;
    @Autowired WorkerRepository workerRepository;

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

    // ── helpers ──────────────────────────────────────────────────

    private ResponseEntity<String> book(AuthResponseDto who, LocalDate date, int days) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", who.getCustomerId());
        body.put("workerId", workerId);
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
