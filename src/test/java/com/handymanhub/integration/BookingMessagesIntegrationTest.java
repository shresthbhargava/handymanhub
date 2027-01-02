package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TestCustomer;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Notes on a booking: only its customer and its worker read and write them,
 * while it is open; posting is rate-limited per user, and a body is never logged.
 */
@ExtendWith(OutputCaptureExtension.class)
class BookingMessagesIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Autowired PilotFixtures fixtures;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired SkillRepository skills;

    private TestStaff admin;
    private TestCustomer customer;
    private TestWorker worker;
    private long bookingId;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        worker = fixtures.worker(null);
        bookingId = book(worker, customer, admin, 1);
    }

    @Test
    void theCustomerAndTheWorkerWriteToEachOtherAndReadTheThreadNewestLast() throws Exception {
        assertEquals(HttpStatus.CREATED, post(customer.token(), "  Please bring a ladder.  ").getStatusCode());
        clock.set(clock.instant().plusSeconds(30));
        ResponseEntity<String> reply = post(worker.token(), "I will, see you at 9.");
        assertEquals(HttpStatus.CREATED, reply.getStatusCode(), reply.getBody());
        JsonNode sent = json.readTree(reply.getBody());
        assertEquals("WORKER", sent.get("from").asText());
        assertTrue(sent.get("mine").asBoolean());

        for (var reader : List.of(Map.entry(customer.token(), "CUSTOMER"), Map.entry(worker.token(), "WORKER"))) {
            ResponseEntity<String> read = get(reader.getKey());
            assertEquals(HttpStatus.OK, read.getStatusCode(), read.getBody());
            JsonNode thread = json.readTree(read.getBody());
            assertEquals(2, thread.size());
            assertEquals("Please bring a ladder.", thread.get(0).get("body").asText());
            assertEquals("CUSTOMER", thread.get(0).get("from").asText());
            assertEquals("I will, see you at 9.", thread.get(1).get("body").asText());
            assertEquals("WORKER", thread.get(1).get("from").asText());
            for (JsonNode message : thread) {
                assertEquals(reader.getValue().equals(message.get("from").asText()), message.get("mine").asBoolean());
                Set<String> fields = new HashSet<>();
                message.fieldNames().forEachRemaining(fields::add);
                assertEquals(Set.of("id", "from", "mine", "body", "createdAt"), fields);
            }
            assertTrue(Instant.parse(thread.get(0).get("createdAt").asText())
                    .isBefore(Instant.parse(thread.get(1).get("createdAt").asText())));
        }
        assertEquals(customer.userId(), jdbc.queryForObject(
                "SELECT sender_user_id FROM booking_messages WHERE booking_id = ? ORDER BY id LIMIT 1",
                Long.class, bookingId));
    }

    @Test
    void nobodyElseReadsOrWritesThemNotEvenAnAdmin() {
        post(customer.token(), "Only for the worker");
        TestCustomer otherCustomer = fixtures.customer();
        TestWorker otherWorker = fixtures.worker(null);
        List<String> strangers = List.of(otherCustomer.token(), otherWorker.token(), admin.token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token());

        for (String token : strangers) {
            assertEquals(HttpStatus.FORBIDDEN, get(token).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, post(token, "Hello").getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED, get(null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, post(null, "Hello").getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.GET, "/api/v1/bookings/999999999/messages",
                customer.token(), null).getStatusCode());
        assertEquals(1, count());
    }

    @Test
    void aMessageIsOneToFiveHundredCharactersOnceTrimmed() {
        for (String refused : List.of("", "   ", "\n\t ", "x".repeat(501))) {
            assertEquals(HttpStatus.BAD_REQUEST, post(customer.token(), refused).getStatusCode(),
                    refused.length() + " characters");
        }
        assertEquals(HttpStatus.BAD_REQUEST,
                send(HttpMethod.POST, url(), customer.token(), Map.of()).getStatusCode());
        assertEquals(0, count());

        assertEquals(HttpStatus.CREATED, post(customer.token(), "  " + "न".repeat(500) + "  ").getStatusCode());
        assertEquals(HttpStatus.CREATED, post(worker.token(), "ok").getStatusCode());
        assertEquals("न".repeat(500), jdbc.queryForObject(
                "SELECT body FROM booking_messages WHERE booking_id = ? ORDER BY id LIMIT 1", String.class, bookingId));
    }

    @Test
    void anOpenBookingTakesMessagesAndAFinishedOneIsReadOnly() {
        for (String status : List.of("PENDING", "CONFIRMED", "IN_PROGRESS")) {
            jdbc.update("UPDATE bookings SET status = ? WHERE id = ?", status, bookingId);
            assertEquals(HttpStatus.CREATED, post(customer.token(), "While " + status).getStatusCode(), status);
            assertEquals(HttpStatus.CREATED, post(worker.token(), "While " + status).getStatusCode(), status);
        }
        for (String status : List.of("COMPLETED", "CANCELLED")) {
            jdbc.update("UPDATE bookings SET status = ? WHERE id = ?", status, bookingId);
            assertEquals(HttpStatus.CONFLICT, post(customer.token(), "After").getStatusCode(), status);
            assertEquals(HttpStatus.CONFLICT, post(worker.token(), "After").getStatusCode(), status);
            assertEquals(HttpStatus.OK, get(customer.token()).getStatusCode(), status);
            assertEquals(HttpStatus.OK, get(worker.token()).getStatusCode(), status);
        }
        assertEquals(6, count());
    }

    @Test
    void aUserPostsAtMostTwentyInTenMinutes() {
        for (int i = 0; i < 20; i++) {
            assertEquals(HttpStatus.CREATED, post(customer.token(), "Message " + i).getStatusCode(), "message " + i);
        }
        ResponseEntity<String> refused = post(customer.token(), "One too many");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, refused.getStatusCode());
        assertNotNull(refused.getHeaders().getFirst("Retry-After"));
        // Per user: the worker still can.
        assertEquals(HttpStatus.CREATED, post(worker.token(), "Still here").getStatusCode());
        // Counted on every booking of theirs.
        long other = book(fixtures.worker(null), customer, admin, 3);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS,
                send(HttpMethod.POST, "/api/v1/bookings/" + other + "/messages", customer.token(),
                        Map.of("body", "Elsewhere")).getStatusCode());

        clock.set(clock.instant().plus(10, ChronoUnit.MINUTES).plusSeconds(1));
        assertEquals(HttpStatus.CREATED, post(customer.token(), "Later").getStatusCode());
        assertEquals(22, count());
    }

    @Test
    void aBodyIsNeverLogged(CapturedOutput output) {
        String secret = "body-" + UUID.randomUUID();

        assertEquals(HttpStatus.CREATED, post(customer.token(), "Gate code " + secret).getStatusCode());
        get(customer.token());
        get(worker.token());
        post(fixtures.customer().token(), secret);
        post(customer.token(), secret + "x".repeat(600));

        assertFalse(output.getAll().contains(secret), "a message body reached the log");
        assertTrue(output.getAll().contains("Booking message posted"));
    }

    @Test
    void aMessageGoesWithItsBooking() {
        post(customer.token(), "Bye");
        jdbc.update("DELETE FROM booking_messages WHERE booking_id = ?", bookingId);
        assertEquals(0, count());
    }

    // ── the pilot server ─────────────────────────────────────────

    /** With the marketplace closed, /bookings/** is admin-only, and admins read no messages: nobody does. */
    @Nested
    @TestPropertySource(properties = "app.marketplace.public=false")
    class WithTheMarketplaceClosed {

        @Autowired PilotFixtures ownFixtures;
        @Autowired TestRestTemplate ownHttp;

        @Test
        void nobodyReadsOrWritesMessages() {
            ownHttp.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
            TestStaff ownAdmin = ownFixtures.admin();
            TestCustomer ownCustomer = ownFixtures.customer();
            TestWorker ownWorker = ownFixtures.worker(null);
            long id = book(ownHttp, ownWorker, ownCustomer, ownAdmin, 1);
            String path = "/api/v1/bookings/" + id + "/messages";

            for (String token : List.of(ownCustomer.token(), ownWorker.token(), ownAdmin.token())) {
                assertEquals(HttpStatus.FORBIDDEN, send(ownHttp, HttpMethod.GET, path, token, null).getStatusCode());
                assertEquals(HttpStatus.FORBIDDEN,
                        send(ownHttp, HttpMethod.POST, path, token, Map.of("body", "Hello")).getStatusCode());
            }
            assertEquals(0L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM booking_messages WHERE booking_id = ?", Long.class, id));
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM booking_messages WHERE booking_id = ?", Long.class, bookingId);
    }

    private String url() {
        return "/api/v1/bookings/" + bookingId + "/messages";
    }

    private ResponseEntity<String> get(String token) {
        return send(HttpMethod.GET, url(), token, null);
    }

    private ResponseEntity<String> post(String token, String body) {
        return send(HttpMethod.POST, url(), token, Map.of("body", body));
    }

    // A pilot listing: only an admin may book it (ListingVisibility).
    private long book(TestWorker who, TestCustomer forWhom, TestStaff by, int inDays) {
        return book(http, who, forWhom, by, inDays);
    }

    private long book(TestRestTemplate client, TestWorker who, TestCustomer forWhom, TestStaff by, int inDays) {
        Skill skill = new Skill();
        skill.setName("Messages skill " + UUID.randomUUID());
        skill.setCategory("Test");
        Long skillId = skills.save(skill).getId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", forWhom.customerId());
        body.put("workerId", who.workerListingId());
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now(INDIA).plusDays(inDays).toString());
        body.put("address", "7 Arera Colony, Bhopal");
        ResponseEntity<String> created = send(client, HttpMethod.POST, "/api/v1/bookings", by.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        try {
            return json.readTree(created.getBody()).get("id").asLong();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        return send(http, method, url, token, body);
    }

    private static ResponseEntity<String> send(TestRestTemplate client, HttpMethod method, String url, String token,
                                               Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return client.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
