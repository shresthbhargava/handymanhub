package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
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
 * The detailed customer rating: who may rate which booking and how often, the
 * averages (which skip a part nobody gave, and hidden reviews), the lists, a
 * worker's own feedback, and an admin hiding an abusive review.
 */
class CustomerRatingIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired SkillRepository skills;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private TestStaff admin;
    private TestCustomer customer;
    private Long skillId;
    private Long workerId;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        jdbc.update("UPDATE customers SET name = 'Meena Sharma' WHERE id = ?", customer.customerId());
        Skill skill = new Skill();
        skill.setName("Rating skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skillId = skills.save(skill).getId();
        String phone = "8" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
        workerId = workerService.create("Rated Worker", phone, "462001", new BigDecimal("700"), null).getId();
        workerSkillService.assign(workerId, skillId, 3);
    }

    // ── who may rate, and how often ──────────────────────────────

    @Test
    void theCustomerRatesACompletedBookingOnceWithEveryPart() throws Exception {
        long bookingId = completedBooking(customer, workerId);

        ResponseEntity<String> created = rate(customer, full(bookingId, 4, 5, 4, 3, 5, "Neat and on time"));
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        JsonNode body = json.readTree(created.getBody());
        assertEquals(bookingId, body.get("bookingId").asLong());
        assertEquals(5, body.get("punctuality").asInt());
        assertEquals("Neat and on time", body.get("comment").asText());

        ResponseEntity<String> again = rate(customer, full(bookingId, 1, 1, 1, 1, 1, "again"));
        assertEquals(HttpStatus.CONFLICT, again.getStatusCode(), again.getBody());

        JsonNode rating = get("/api/v1/workers/" + workerId + "/rating", null);
        assertEquals(4.0, rating.get("averageRating").asDouble());
        assertEquals(1, rating.get("totalReviews").asLong());
        assertEquals(5.0, rating.get("punctuality").asDouble());
        assertEquals(4.0, rating.get("workQuality").asDouble());
        assertEquals(3.0, rating.get("behaviour").asDouble());
        assertEquals(5.0, rating.get("cleanliness").asDouble());
    }

    @Test
    void aBookingNotYetCompletedIsRefused() throws Exception {
        long bookingId = booking(customer, workerId);
        assertEquals(HttpStatus.CONFLICT, rate(customer, Map.of("bookingId", bookingId, "rating", 5)).getStatusCode());
        move(bookingId, "CONFIRMED");
        assertEquals(HttpStatus.CONFLICT, rate(customer, Map.of("bookingId", bookingId, "rating", 5)).getStatusCode());
    }

    @Test
    void onlyTheBookingsOwnCustomerMayRateIt() throws Exception {
        long bookingId = completedBooking(customer, workerId);
        TestCustomer other = fixtures.customer();
        assertEquals(HttpStatus.FORBIDDEN, rate(other, Map.of("bookingId", bookingId, "rating", 1)).getStatusCode());
        TestWorker worker = fixtures.worker(null);
        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/reviews", worker.token(),
                Map.of("bookingId", bookingId, "rating", 5)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/reviews", admin.token(),
                Map.of("bookingId", bookingId, "rating", 5)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.POST, "/api/v1/reviews", null,
                Map.of("bookingId", bookingId, "rating", 5)).getStatusCode());
        assertEquals(0, get("/api/v1/workers/" + workerId + "/rating", null).get("totalReviews").asLong());
    }

    @Test
    void partsOutOfOneToFiveAndLongCommentsAreRefused() throws Exception {
        long bookingId = completedBooking(customer, workerId);
        for (String part : List.of("rating", "punctuality", "workQuality", "behaviour", "cleanliness")) {
            for (int bad : new int[]{0, 6}) {
                Map<String, Object> body = new HashMap<>(Map.of("bookingId", bookingId, "rating", 3));
                body.put(part, bad);
                assertEquals(HttpStatus.BAD_REQUEST, rate(customer, body).getStatusCode(), part + "=" + bad);
            }
        }
        assertEquals(HttpStatus.BAD_REQUEST,
                rate(customer, Map.of("bookingId", bookingId, "rating", 3, "comment", "x".repeat(501))).getStatusCode());
        assertEquals(HttpStatus.CREATED,
                rate(customer, Map.of("bookingId", bookingId, "rating", 3, "comment", "x".repeat(500))).getStatusCode());
    }

    // ── the averages and the lists ───────────────────────────────

    @Test
    void averagesSkipPartsNobodyGave() throws Exception {
        // An older review: overall only, as every review before V45 is.
        assertEquals(HttpStatus.CREATED, rate(customer,
                Map.of("bookingId", completedBooking(customer, workerId), "rating", 2)).getStatusCode());
        assertEquals(HttpStatus.CREATED, rate(customer,
                full(completedBooking(customer, workerId), 5, 4, 5, 5, 3, null)).getStatusCode());

        JsonNode rating = get("/api/v1/workers/" + workerId + "/rating", null);
        assertEquals(3.5, rating.get("averageRating").asDouble());
        assertEquals(2, rating.get("totalReviews").asLong());
        assertEquals(4.0, rating.get("punctuality").asDouble());
        assertEquals(3.0, rating.get("cleanliness").asDouble());
    }

    @Test
    void aWorkerWithNoReviewsHasZeroAndNoParts() throws Exception {
        JsonNode rating = get("/api/v1/workers/" + workerId + "/rating", null);
        assertEquals(0.0, rating.get("averageRating").asDouble());
        assertEquals(0, rating.get("totalReviews").asLong());
        for (String part : List.of("punctuality", "workQuality", "behaviour", "cleanliness")) {
            assertTrue(rating.get(part).isNull(), part);
        }
    }

    @Test
    void reviewsAreListedNewestFirstTenAPageNamingTheReviewerByFirstNameAndInitial() throws Exception {
        for (int i = 1; i <= 11; i++) {
            assertEquals(HttpStatus.CREATED, rate(customer, Map.of("bookingId", completedBooking(customer, workerId),
                    "rating", 1 + i % 5, "comment", "review " + i)).getStatusCode());
        }
        JsonNode first = get("/api/v1/reviews/worker/" + workerId, null);
        assertEquals(10, first.get("content").size());
        assertEquals(11, first.get("page").get("totalElements").asInt());
        assertEquals("review 11", first.get("content").get(0).get("comment").asText());
        assertEquals("Meena S.", first.get("content").get(0).get("reviewerName").asText());
        JsonNode second = get("/api/v1/reviews/worker/" + workerId + "?page=1", null);
        assertEquals("review 1", second.get("content").get(0).get("comment").asText());
    }

    @Test
    void aCustomerReadsBackOnlyTheirOwnReviews() throws Exception {
        long mine = completedBooking(customer, workerId);
        rate(customer, Map.of("bookingId", mine, "rating", 4));
        TestCustomer other = fixtures.customer();
        rate(other, Map.of("bookingId", completedBooking(other, workerId), "rating", 1));

        JsonNode own = get("/api/v1/me/reviews", customer.token());
        assertEquals(1, own.size());
        assertEquals(mine, own.get(0).get("bookingId").asLong());
        assertEquals(4, own.get(0).get("rating").asInt());
        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, "/api/v1/me/reviews", admin.token(), null).getStatusCode());
    }

    // ── a worker's own feedback ──────────────────────────────────

    @Test
    void aWorkerSeesTheirOwnRatingAndReviews() throws Exception {
        TestWorker worker = fixtures.worker(null);
        long bookingId = completedBooking(customer, worker.workerListingId());
        rate(customer, full(bookingId, 5, 4, 5, 4, 5, "Very good"));

        JsonNode feedback = get("/api/v1/me/feedback", worker.token());
        assertEquals(5.0, feedback.get("rating").get("averageRating").asDouble());
        assertEquals(1, feedback.get("rating").get("totalReviews").asLong());
        assertEquals(4.0, feedback.get("rating").get("punctuality").asDouble());
        JsonNode review = feedback.get("reviews").get("content").get(0);
        assertEquals("Very good", review.get("comment").asText());
        assertEquals("Meena S.", review.get("reviewerName").asText());

        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.GET, "/api/v1/me/feedback", customer.token(), null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, send(HttpMethod.GET, "/api/v1/me/feedback", null, null).getStatusCode());
    }

    @Test
    void aWorkerWithNoReviewsGetsAnEmptyFeedback() throws Exception {
        TestWorker worker = fixtures.worker(null);
        JsonNode feedback = get("/api/v1/me/feedback", worker.token());
        assertEquals(0, feedback.get("rating").get("totalReviews").asLong());
        assertEquals(0, feedback.get("reviews").get("content").size());
    }

    // ── moderation ───────────────────────────────────────────────

    @Test
    void anAdminHidesAnAbusiveReviewFromEveryAverageAndList() throws Exception {
        rate(customer, full(completedBooking(customer, workerId), 4, 4, 4, 4, 4, "Fine"));
        String abuse = "abusive words " + UUID.randomUUID();
        JsonNode bad = json.readTree(rate(customer, full(completedBooking(customer, workerId), 1, 1, 1, 1, 1, abuse))
                .getBody());
        long badId = bad.get("id").asLong();

        assertEquals(HttpStatus.FORBIDDEN, send(HttpMethod.POST, "/api/v1/admin/reviews/" + badId + "/hide",
                customer.token(), null).getStatusCode());
        for (int i = 0; i < 2; i++) {
            ResponseEntity<String> hidden = send(HttpMethod.POST, "/api/v1/admin/reviews/" + badId + "/hide",
                    admin.token(), null);
            assertEquals(HttpStatus.OK, hidden.getStatusCode(), hidden.getBody());
            assertTrue(json.readTree(hidden.getBody()).get("hidden").asBoolean());
        }

        JsonNode rating = get("/api/v1/workers/" + workerId + "/rating", null);
        assertEquals(4.0, rating.get("averageRating").asDouble());
        assertEquals(1, rating.get("totalReviews").asLong());
        assertEquals(4.0, rating.get("punctuality").asDouble());
        String list = send(HttpMethod.GET, "/api/v1/reviews/worker/" + workerId, null, null).getBody();
        assertFalse(list.contains(abuse), list);

        // The admin still sees it, marked hidden.
        JsonNode adminList = get("/api/v1/admin/reviews?workerId=" + workerId, admin.token());
        assertEquals(2, adminList.get("content").size());
        assertTrue(adminList.get("content").get(0).get("hidden").asBoolean());

        // One audit row, naming the review and not what it said.
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM audit_events WHERE action = 'REVIEW_HIDDEN' AND entity_id = ?", String.valueOf(badId));
        assertEquals(1, rows.size());
        assertEquals("review", rows.get(0).get("entity_type"));
        assertEquals(admin.userId(), ((Number) rows.get(0).get("actor_user_id")).longValue());
        assertFalse(rows.toString().contains(abuse), rows.toString());
        assertFalse(rows.toString().contains("abusive"), rows.toString());
    }

    @Test
    void hidingAReviewThatDoesNotExistIsANotFound() {
        assertEquals(HttpStatus.NOT_FOUND, send(HttpMethod.POST, "/api/v1/admin/reviews/987654321/hide",
                admin.token(), null).getStatusCode());
    }

    @Test
    void aHiddenReviewLeavesTheWorkersOwnFeedbackToo() throws Exception {
        TestWorker worker = fixtures.worker(null);
        long id = json.readTree(rate(customer, Map.of("bookingId", completedBooking(customer, worker.workerListingId()),
                "rating", 1, "comment", "rude")).getBody()).get("id").asLong();
        send(HttpMethod.POST, "/api/v1/admin/reviews/" + id + "/hide", admin.token(), null);
        JsonNode feedback = get("/api/v1/me/feedback", worker.token());
        assertEquals(0, feedback.get("rating").get("totalReviews").asLong());
        assertEquals(0, feedback.get("reviews").get("content").size());
    }

    // ── helpers ──────────────────────────────────────────────────

    private static Map<String, Object> full(long bookingId, int rating, int punctuality, int workQuality,
                                            int behaviour, int cleanliness, String comment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bookingId", bookingId);
        body.put("rating", rating);
        body.put("punctuality", punctuality);
        body.put("workQuality", workQuality);
        body.put("behaviour", behaviour);
        body.put("cleanliness", cleanliness);
        if (comment != null) body.put("comment", comment);
        return body;
    }

    private ResponseEntity<String> rate(TestCustomer who, Map<String, Object> body) {
        return send(HttpMethod.POST, "/api/v1/reviews", who.token(), body);
    }

    private long completedBooking(TestCustomer who, Long listing) throws Exception {
        long id = booking(who, listing);
        for (String next : List.of("CONFIRMED", "IN_PROGRESS", "COMPLETED")) move(id, next);
        return id;
    }

    private void move(long bookingId, String next) {
        ResponseEntity<String> moved = send(HttpMethod.PATCH,
                "/api/v1/bookings/" + bookingId + "/status?status=" + next, admin.token(), null);
        assertEquals(HttpStatus.OK, moved.getStatusCode(), moved.getBody());
    }

    private long booking(TestCustomer who, Long listing) throws Exception {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM worker_skills WHERE worker_id = ? AND skill_id = ?",
                Integer.class, listing, skillId) == 0) {
            workerSkillService.assign(listing, skillId, 2);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", who.customerId());
        body.put("workerId", listing);
        body.put("skillId", skillId);
        // Far apart, so no two bookings of one worker overlap.
        body.put("scheduledDate", LocalDate.now(INDIA).plusDays(nextDay++).toString());
        body.put("address", "7 Arera Colony, Bhopal");
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", admin.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        return json.readTree(created.getBody()).get("id").asLong();
    }

    private int nextDay = 0;

    private JsonNode get(String url, String token) throws Exception {
        ResponseEntity<String> response = send(HttpMethod.GET, url, token, null);
        assertEquals(HttpStatus.OK, response.getStatusCode(), url + " " + response.getBody());
        return json.readTree(response.getBody());
    }

    private ResponseEntity<String> send(HttpMethod method, String url, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
