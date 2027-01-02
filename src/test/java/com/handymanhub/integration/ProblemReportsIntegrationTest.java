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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Problems a customer reports: checked, rate-limited, never logged; the customer
 * sees their own, an admin sees all and moves them, each move audited without
 * the text.
 */
@ExtendWith(OutputCaptureExtension.class)
class ProblemReportsIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final String MINE = "/api/v1/me/problems";
    private static final String ADMIN = "/api/v1/admin/problems";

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
    private int booked;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        worker = fixtures.worker(null);
        bookingId = book(customer);
    }

    @Test
    void aCustomerReportsAndSeesTheirOwnReportsAndTheirStatus() throws Exception {
        JsonNode sent = created(report(customer.token(), bookingId, "NO_SHOW", "  The worker did not come at all.  "));
        assertEquals("OPEN", sent.get("status").asText());
        assertEquals(bookingId, sent.get("bookingId").asLong());
        assertEquals("The worker did not come at all.", sent.get("description").asText());
        created(report(customer.token(), null, "APP", "The app would not open."));

        JsonNode mine = json.readTree(send(HttpMethod.GET, MINE, customer.token(), null).getBody());
        assertEquals(2, mine.size());
        assertEquals("APP", mine.get(0).get("category").asText());
        assertTrue(mine.get(1).get("bookingId").isNumber());
        assertTrue(mine.get(0).get("bookingId").isNull());
        // Someone else's are not among them.
        assertEquals("[]", send(HttpMethod.GET, MINE, fixtures.customer().token(), null).getBody());
    }

    @Test
    void theReportIsCheckedAndOnlyAboutTheCustomersOwnBooking() {
        for (String refused : List.of("", "short one", " ".repeat(20), "x".repeat(1001))) {
            assertEquals(HttpStatus.BAD_REQUEST, report(customer.token(), null, "OTHER", refused).getStatusCode(),
                    refused.length() + " characters");
        }
        assertEquals(HttpStatus.BAD_REQUEST, report(customer.token(), null, "LATE", "Came two hours late.")
                .getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.POST, MINE, customer.token(),
                Map.of("description", "No category given here.")).getStatusCode());
        long someoneElses = book(fixtures.customer());
        assertEquals(HttpStatus.NOT_FOUND, report(customer.token(), someoneElses, "QUALITY", "Poor work on the wall.")
                .getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, report(customer.token(), 999_999_999L, "QUALITY", "Poor work on the wall.")
                .getStatusCode());
        assertEquals(0L, count());

        assertEquals(HttpStatus.CREATED, report(customer.token(), null, "OTHER", "x".repeat(10)).getStatusCode());
        assertEquals(HttpStatus.CREATED, report(customer.token(), null, "OTHER", "न".repeat(1000)).getStatusCode());
        for (String category : List.of("QUALITY", "BEHAVIOUR", "PAYMENT")) {
            assertEquals(HttpStatus.CREATED, report(customer.token(), bookingId, category, "Something went wrong.")
                    .getStatusCode(), category);
        }
    }

    @Test
    void aCustomerSendsAtMostFiveAnHour() {
        for (int i = 0; i < 5; i++) {
            assertEquals(HttpStatus.CREATED, report(customer.token(), null, "APP", "Report number " + i).getStatusCode());
        }
        ResponseEntity<String> refused = report(customer.token(), null, "APP", "One report too many");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, refused.getStatusCode());
        assertNotNull(refused.getHeaders().getFirst("Retry-After"));
        clock.set(clock.instant().plus(1, ChronoUnit.HOURS).plusSeconds(1));
        assertEquals(HttpStatus.CREATED, report(customer.token(), null, "APP", "An hour later now").getStatusCode());
    }

    @Test
    void onlyCustomersReportAndOnlyAdminsListOrMoveThem() throws Exception {
        long id = created(report(customer.token(), bookingId, "QUALITY", "The tap still leaks.")).get("id").asLong();
        List<String> notCustomers = List.of(admin.token(), worker.token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token());
        for (String token : notCustomers) {
            assertEquals(HttpStatus.FORBIDDEN, report(token, null, "APP", "I am not a customer.").getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, MINE, token, null).getStatusCode());
        }
        List<String> notAdmins = List.of(customer.token(), worker.token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token());
        for (String token : notAdmins) {
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, ADMIN, token, null).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.PATCH, ADMIN + "/" + id, token,
                    Map.of("status", "RESOLVED")).getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.GET, ADMIN, null, null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.GET, MINE, null, null).getStatusCode());
        assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM problem_reports WHERE id = ?", String.class, id));
    }

    @Test
    void anAdminFiltersByStatusAndMovesOneAuditedWithoutTheText() throws Exception {
        String text = "The worker was rude " + UUID.randomUUID();
        long id = created(report(customer.token(), bookingId, "BEHAVIOUR", text)).get("id").asLong();
        long other = created(report(customer.token(), null, "APP", "The app froze twice.")).get("id").asLong();

        JsonNode all = json.readTree(send(HttpMethod.GET, ADMIN, admin.token(), null).getBody());
        JsonNode row = find(all, id);
        assertEquals("Test Customer", row.get("customerName").asText());
        assertEquals("Test Worker", row.get("workerName").asText());
        assertEquals(text, row.get("description").asText());
        assertNotNull(find(all, other));

        ResponseEntity<String> moved = send(HttpMethod.PATCH, ADMIN + "/" + id, admin.token(), Map.of("status", "REVIEWING"));
        assertEquals(HttpStatus.OK, moved.getStatusCode(), moved.getBody());
        assertEquals("REVIEWING", json.readTree(moved.getBody()).get("status").asText());
        send(HttpMethod.PATCH, ADMIN + "/" + id, admin.token(), Map.of("status", "RESOLVED"));

        JsonNode resolved = json.readTree(send(HttpMethod.GET, ADMIN + "?status=RESOLVED", admin.token(), null).getBody());
        assertNotNull(find(resolved, id));
        assertNull(find(resolved, other));
        JsonNode open = json.readTree(send(HttpMethod.GET, ADMIN + "?status=OPEN", admin.token(), null).getBody());
        assertNull(find(open, id));
        assertNotNull(find(open, other));
        assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.GET, ADMIN + "?status=LOST", admin.token(), null)
                .getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, send(HttpMethod.PATCH, ADMIN + "/" + id, admin.token(),
                Map.of("status", "CLOSED")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.PATCH, ADMIN + "/999999999", admin.token(),
                Map.of("status", "RESOLVED")).getStatusCode());

        // The customer sees where theirs stands.
        JsonNode mine = json.readTree(send(HttpMethod.GET, MINE, customer.token(), null).getBody());
        assertEquals("RESOLVED", find(mine, id).get("status").asText());

        List<Map<String, Object>> audited = jdbc.queryForList(
                "SELECT actor_user_id, actor_role, action, details_json FROM audit_events "
                        + "WHERE entity_type = 'problem_report' AND entity_id = ? ORDER BY id", String.valueOf(id));
        assertEquals(2, audited.size());
        assertEquals("PROBLEM_REPORT_STATUS_CHANGED", audited.get(0).get("action"));
        assertEquals(admin.userId(), ((Number) audited.get(0).get("actor_user_id")).longValue());
        assertTrue(String.valueOf(audited.get(0).get("details_json")).contains("REVIEWING"));
        assertTrue(String.valueOf(audited.get(1).get("details_json")).contains("RESOLVED"));
        for (Map<String, Object> event : audited) {
            assertFalse(String.valueOf(event.get("details_json")).contains("rude"), "the text was audited");
        }
    }

    @Test
    void aDescriptionIsNeverLogged(CapturedOutput output) {
        String secret = "secret-" + UUID.randomUUID();
        report(customer.token(), bookingId, "OTHER", "Gate code is " + secret);
        report(customer.token(), null, "OTHER", secret + "x".repeat(1000));
        report(customer.token(), null, "NOPE", "Gate code is " + secret);
        send(HttpMethod.GET, ADMIN, admin.token(), null);
        assertFalse(output.getAll().contains(secret), "a description reached the log");
        assertTrue(output.getAll().contains("Problem reported"));
    }

    // ── helpers ──────────────────────────────────────────────────

    private static JsonNode find(JsonNode list, long id) {
        for (JsonNode each : list) if (each.get("id").asLong() == id) return each;
        return null;
    }

    private long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM problem_reports WHERE customer_id = ?", Long.class,
                customer.customerId());
    }

    private ResponseEntity<String> report(String token, Long booking, String category, String description) {
        Map<String, Object> body = new HashMap<>();
        body.put("bookingId", booking);
        body.put("category", category);
        body.put("description", description);
        return send(HttpMethod.POST, MINE, token, body);
    }

    private JsonNode created(ResponseEntity<String> response) throws Exception {
        assertEquals(HttpStatus.CREATED, response.getStatusCode(), response.getBody());
        return json.readTree(response.getBody());
    }

    private long book(TestCustomer forWhom) {
        Skill skill = new Skill();
        skill.setName("Problem skill " + UUID.randomUUID());
        skill.setCategory("Test");
        Long skillId = skills.save(skill).getId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", forWhom.customerId());
        body.put("workerId", worker.workerListingId());
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now(INDIA).plusDays(++booked).toString());
        body.put("address", "7 Arera Colony, Bhopal");
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", admin.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        try {
            return json.readTree(created.getBody()).get("id").asLong();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
