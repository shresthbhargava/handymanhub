package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.service.ContractorService;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.marketplace.service.WorkerSkillService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Customers and workers never get each other's phone number or email, nor a
 * contractor's: they talk only through a booking's notes. Every read a customer
 * or a worker makes about the other party is checked for a "phone" or "email"
 * field at any depth, and for the values themselves.
 */
class CounterpartyContactPrivacyIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired ContractorService contractorService;
    @Autowired SkillRepository skills;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private TestStaff admin;
    private TestCustomer customer;
    private String customerEmail;
    private String pincode;
    private Long skillId;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        customerEmail = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, customer.userId());
        pincode = digits(6);
        Skill skill = new Skill();
        skill.setName("Privacy skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skillId = skills.save(skill).getId();
    }

    @Test
    void aCustomerGetsNoPhoneOrEmailOfAWorkerOrContractor() throws Exception {
        String workerPhone = "8" + digits(9);
        String contractorPhone = "7" + digits(9);
        String contractorEmail = "crew-" + UUID.randomUUID() + "@test.invalid";
        Long contractorId = contractorService.create("Crew", contractorPhone, contractorEmail, pincode, "Crew Co")
                .getId();
        jdbc.update("UPDATE contractors SET verified = TRUE WHERE id = ?", contractorId);
        Long workerId = workerService.create("Listed Worker", workerPhone, pincode, new BigDecimal("600"), contractorId)
                .getId();
        workerSkillService.assign(workerId, skillId, 4);
        long bookingId = book(workerId);
        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) {
            assertEquals(HttpStatus.OK, send(HttpMethod.PATCH,
                    "/api/v1/bookings/" + bookingId + "/status?status=" + next, admin.token(), null).getStatusCode());
        }
        ResponseEntity<String> reviewed = send(HttpMethod.POST, "/api/v1/reviews", customer.token(),
                Map.of("bookingId", bookingId, "rating", 5, "comment", "Good work"));
        assertEquals(HttpStatus.CREATED, reviewed.getStatusCode(), reviewed.getBody());

        List<String> reads = List.of(
                "/api/v1/workers?pincode=" + pincode,
                "/api/v1/workers/" + workerId,
                "/api/v1/workers/available?pincode=" + pincode,
                "/api/v1/workers/contractor/" + contractorId,
                "/api/v1/workers/search?skillId=" + skillId + "&pincode=" + pincode,
                "/api/v1/workers/find?skillId=" + skillId + "&pincode=" + pincode,
                "/api/v1/workers/find?area=" + pincode.substring(0, 3) + "&minRating=4&verifiedOnly=false",
                "/api/v1/workers/" + workerId + "/skills",
                "/api/v1/reviews/worker/" + workerId,
                "/api/v1/workers/" + workerId + "/rating",
                "/api/v1/contractors",
                "/api/v1/contractors/verified",
                "/api/v1/contractors/" + contractorId,
                "/api/v1/contractors/pincode/" + pincode,
                "/api/v1/bookings",
                "/api/v1/bookings/" + bookingId,
                "/api/v1/bookings/customer/" + customer.customerId());
        for (String url : reads) {
            for (String token : Arrays.asList(customer.token(), null)) {
                ResponseEntity<String> response = send(HttpMethod.GET, url, token, null);
                if (token == null && response.getStatusCode() == HttpStatus.UNAUTHORIZED) continue;
                assertEquals(HttpStatus.OK, response.getStatusCode(), url + " " + response.getBody());
                assertNoContact(response.getBody(), url, workerPhone, contractorPhone, contractorEmail);
            }
        }
        // The admin still sees them.
        assertTrue(send(HttpMethod.GET, "/api/v1/contractors/" + contractorId, admin.token(), null).getBody()
                .contains(contractorPhone));
        assertTrue(send(HttpMethod.GET, "/api/v1/workers/" + workerId, admin.token(), null).getBody()
                .contains(workerPhone));
    }

    // A review names its writer by first name and last initial only: never the
    // full name, the customer's id, or the booking (which would lead to both).
    @Test
    void publicReviewsNameTheCustomerByFirstNameAndInitialOnly() throws Exception {
        jdbc.update("UPDATE customers SET name = 'Meena Sharma' WHERE id = ?", customer.customerId());
        String customerPhone = "9" + digits(9);
        jdbc.update("UPDATE customers SET phone = ? WHERE id = ?", customerPhone, customer.customerId());
        TestWorker worker = fixtures.worker(null);
        long bookingId = book(worker.workerListingId());
        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) {
            assertEquals(HttpStatus.OK, send(HttpMethod.PATCH,
                    "/api/v1/bookings/" + bookingId + "/status?status=" + next, admin.token(), null).getStatusCode());
        }
        Map<String, Object> review = new LinkedHashMap<>(Map.of("bookingId", bookingId, "rating", 4,
                "punctuality", 5, "workQuality", 4, "behaviour", 4, "cleanliness", 3, "comment", "Good work"));
        assertEquals(HttpStatus.CREATED, send(HttpMethod.POST, "/api/v1/reviews", customer.token(), review)
                .getStatusCode());

        // The listing is a pilot participant's, so only an admin reads it by id; the
        // worker reads their own. Both shapes are the public one.
        Map<String, String> reads = Map.of(
                "/api/v1/reviews/worker/" + worker.workerListingId(), admin.token(),
                "/api/v1/me/feedback", worker.token());
        for (Map.Entry<String, String> read : reads.entrySet()) {
            ResponseEntity<String> response = send(HttpMethod.GET, read.getKey(), read.getValue(), null);
            assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
            String body = response.getBody();
            assertNoContact(body, read.getKey(), customerPhone, customerEmail);
            assertTrue(body.contains("\"Meena S.\""), body);
            assertFalse(body.contains("Sharma"), read.getKey() + " has the full name: " + body);
            Set<String> fields = new HashSet<>();
            collectFields(json.readTree(body), fields);
            for (String field : List.of("customerId", "customerName", "bookingId", "userId")) {
                assertFalse(fields.contains(field), read.getKey() + " has " + field + ": " + body);
            }
            assertFalse(body.contains("\"" + customer.customerId() + "\""), body);
        }
    }

    @Test
    void aWorkerGetsNoPhoneOrEmailOfTheCustomer() throws Exception {
        TestWorker worker = fixtures.worker(null);
        String customerPhone = "9" + digits(9);
        jdbc.update("UPDATE customers SET phone = ? WHERE id = ?", customerPhone, customer.customerId());
        long bookingId = book(worker.workerListingId());

        ResponseEntity<String> list = send(HttpMethod.GET, "/api/v1/me/bookings", worker.token(), null);
        assertEquals(HttpStatus.OK, list.getStatusCode(), list.getBody());
        assertNoContact(list.getBody(), "/api/v1/me/bookings", customerPhone, customerEmail);

        ResponseEntity<String> moved = send(HttpMethod.POST, "/api/v1/me/bookings/" + bookingId + "/status",
                worker.token(), Map.of("next", "CONFIRMED"));
        assertEquals(HttpStatus.OK, moved.getStatusCode(), moved.getBody());
        assertNoContact(moved.getBody(), "move", customerPhone, customerEmail);

        // The booking's notes, the one way the two talk, name neither's contact.
        String messages = "/api/v1/bookings/" + bookingId + "/messages";
        assertEquals(HttpStatus.CREATED, send(HttpMethod.POST, messages, customer.token(),
                Map.of("body", "Please bring a ladder")).getStatusCode());
        assertEquals(HttpStatus.CREATED, send(HttpMethod.POST, messages, worker.token(),
                Map.of("body", "Will do")).getStatusCode());
        for (String token : List.of(customer.token(), worker.token())) {
            ResponseEntity<String> thread = send(HttpMethod.GET, messages, token, null);
            assertEquals(HttpStatus.OK, thread.getStatusCode(), thread.getBody());
            assertNoContact(thread.getBody(), messages, customerPhone, customerEmail, worker.phone());
            assertFalse(thread.getBody().contains("userId"), thread.getBody());
        }
    }

    @Test
    void problemReportsAndSavedAddressesNameNoPhoneOrEmail() throws Exception {
        TestWorker worker = fixtures.worker(null);
        String customerPhone = "9" + digits(9);
        jdbc.update("UPDATE customers SET phone = ? WHERE id = ?", customerPhone, customer.customerId());
        long bookingId = book(worker.workerListingId());
        ResponseEntity<String> reported = send(HttpMethod.POST, "/api/v1/me/problems", customer.token(),
                Map.of("bookingId", bookingId, "category", "NO_SHOW", "description", "The worker did not come."));
        assertEquals(HttpStatus.CREATED, reported.getStatusCode(), reported.getBody());
        assertNoContact(reported.getBody(), "report", worker.phone(), customerPhone, customerEmail);
        ResponseEntity<String> saved = send(HttpMethod.POST, "/api/v1/me/addresses", customer.token(),
                Map.of("label", "Home", "addressText", "7 Arera Colony, Bhopal", "pincode", "462016"));
        assertEquals(HttpStatus.CREATED, saved.getStatusCode(), saved.getBody());

        for (String url : List.of("/api/v1/me/problems", "/api/v1/me/addresses")) {
            ResponseEntity<String> read = send(HttpMethod.GET, url, customer.token(), null);
            assertEquals(HttpStatus.OK, read.getStatusCode(), read.getBody());
            assertNoContact(read.getBody(), url, worker.phone(), customerPhone, customerEmail);
        }
        // The admin's list names who sent it and the worker, by name only.
        ResponseEntity<String> all = send(HttpMethod.GET, "/api/v1/admin/problems", admin.token(), null);
        assertEquals(HttpStatus.OK, all.getStatusCode(), all.getBody());
        assertNoContact(all.getBody(), "/api/v1/admin/problems", worker.phone(), customerPhone, customerEmail);
        // And the worker reads none of it.
        for (String url : List.of("/api/v1/me/problems", "/api/v1/me/addresses", "/api/v1/admin/problems")) {
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, url, worker.token(), null).getStatusCode(), url);
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private void assertNoContact(String body, String where, String... values) throws Exception {
        Set<String> fields = new HashSet<>();
        collectFields(json.readTree(body), fields);
        assertFalse(fields.contains("phone"), where + " has a phone field: " + body);
        assertFalse(fields.contains("email"), where + " has an email field: " + body);
        for (String value : values) {
            assertFalse(body.contains(value), where + " holds " + value);
        }
    }

    private static void collectFields(JsonNode node, Set<String> into) {
        if (node.isObject()) {
            node.fields().forEachRemaining(field -> {
                into.add(field.getKey());
                collectFields(field.getValue(), into);
            });
        } else if (node.isArray()) {
            node.forEach(each -> collectFields(each, into));
        }
    }

    private long book(Long workerId) throws Exception {
        String today = LocalDate.now(INDIA).toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customer.customerId());
        body.put("workerId", workerId);
        body.put("skillId", skillId);
        body.put("scheduledDate", today);
        body.put("address", "7 Arera Colony, Bhopal");
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", admin.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        return json.readTree(created.getBody()).get("id").asLong();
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

    private static String digits(int count) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) out.append(ThreadLocalRandom.current().nextInt(10));
        return out.toString();
    }
}
