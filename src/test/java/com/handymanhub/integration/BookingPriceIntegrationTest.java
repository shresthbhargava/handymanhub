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
 * A booking is quoted the worker's daily rate × days when it is made, by the
 * server: a price in the request is ignored, and a later rate change leaves the
 * booking as it was. Only an admin sets a rate, from ₹100 to ₹20,000.
 */
class BookingPriceIntegrationTest extends AbstractIntegrationTest {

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
    private int nextDay = 1;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = fixtures.admin();
        customer = fixtures.customer();
        Skill skill = new Skill();
        skill.setName("Price skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skillId = skills.save(skill).getId();
    }

    @Test
    void theServerQuotesTheRateTimesTheDaysAndIgnoresAPriceSent() throws Exception {
        Long worker = listing(new BigDecimal("650"));
        Map<String, Object> body = booking(worker, 3);
        body.put("quotedDailyRate", 1);
        body.put("quotedTotal", 1);
        body.put("dailyRate", 1);

        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", customer.token(), body);

        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        JsonNode booking = json.readTree(created.getBody());
        assertEquals(0, new BigDecimal("650.00").compareTo(booking.get("quotedDailyRate").decimalValue()), booking.get("quotedDailyRate").toString());
        assertEquals(0, new BigDecimal("1950.00").compareTo(booking.get("quotedTotal").decimalValue()), booking.get("quotedTotal").toString());
        long id = booking.get("id").asLong();
        assertEquals(0, new BigDecimal("1950.00").compareTo(
                jdbc.queryForObject("SELECT quoted_total FROM bookings WHERE id = ?", BigDecimal.class, id)));
    }

    @Test
    void aLaterRateChangeLeavesABookingItsQuote() throws Exception {
        Long worker = listing(new BigDecimal("500"));
        long id = book(worker, 2);

        assertEquals(HttpStatus.OK, setRate(worker, admin.token(), 900).getStatusCode());
        // Through the other way an admin edits a listing, too.
        jdbc.update("UPDATE workers SET daily_rate = 1200 WHERE id = ?", worker);

        JsonNode booking = json.readTree(send(HttpMethod.GET, "/api/v1/bookings/" + id, customer.token(), null)
                .getBody());
        assertEquals(0, new BigDecimal("500.00").compareTo(booking.get("quotedDailyRate").decimalValue()), booking.get("quotedDailyRate").toString());
        assertEquals(0, new BigDecimal("1000.00").compareTo(booking.get("quotedTotal").decimalValue()), booking.get("quotedTotal").toString());
        // A new booking gets the new rate.
        JsonNode next = json.readTree(send(HttpMethod.GET, "/api/v1/bookings/" + book(worker, 2), customer.token(),
                null).getBody());
        assertEquals(0, new BigDecimal("2400.00").compareTo(next.get("quotedTotal").decimalValue()), next.get("quotedTotal").toString());
    }

    // An admin edit of the booking row's other columns keeps the quote too.
    @Test
    void aStatusChangeKeepsTheQuote() throws Exception {
        Long worker = listing(new BigDecimal("750.50"));
        long id = book(worker, 2);
        send(HttpMethod.PATCH, "/api/v1/bookings/" + id + "/cancel", customer.token(), null);

        assertEquals(0, new BigDecimal("1501.00").compareTo(
                jdbc.queryForObject("SELECT quoted_total FROM bookings WHERE id = ?", BigDecimal.class, id)));
    }

    @Test
    void aWorkerWithNoRateIsBookedWithNoQuote() throws Exception {
        Long worker = listing(null);

        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", customer.token(), booking(worker, 2));

        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());
        JsonNode booking = json.readTree(created.getBody());
        assertTrue(booking.get("quotedDailyRate").isNull());
        assertTrue(booking.get("quotedTotal").isNull());
    }

    @Test
    void theWorkerSeesTheQuoteOnTheirOwnBooking() throws Exception {
        PilotFixtures.TestWorker worker = fixtures.worker(null);
        jdbc.update("UPDATE workers SET daily_rate = 800 WHERE id = ?", worker.workerListingId());
        Map<String, Object> body = booking(worker.workerListingId(), 2);
        // A pilot listing: only an admin may book it.
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", admin.token(), body);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), created.getBody());

        JsonNode mine = json.readTree(send(HttpMethod.GET, "/api/v1/me/bookings", worker.token(), null).getBody())
                .get(0);
        assertEquals(0, new BigDecimal("800.00").compareTo(mine.get("quotedDailyRate").decimalValue()), mine.get("quotedDailyRate").toString());
        assertEquals(0, new BigDecimal("1600.00").compareTo(mine.get("quotedTotal").decimalValue()), mine.get("quotedTotal").toString());
    }

    @Test
    void theSearchShowsEachWorkersRate() throws Exception {
        String pincode = digits(6);
        Long rated = workerService.create("Rated", "8" + digits(9), pincode, new BigDecimal("700"), null).getId();
        Long unrated = workerService.create("Unrated", "8" + digits(9), pincode, null, null).getId();
        workerSkillService.assign(rated, skillId, 2);
        workerSkillService.assign(unrated, skillId, 2);

        JsonNode found = json.readTree(send(HttpMethod.GET,
                "/api/v1/workers/search?skillId=" + skillId + "&pincode=" + pincode, customer.token(), null).getBody());

        Map<Long, JsonNode> byWorker = new HashMap<>();
        found.forEach(each -> byWorker.put(each.get("workerId").asLong(), each));
        assertEquals(0, new BigDecimal("700").compareTo(byWorker.get(rated).get("workerDailyRate").decimalValue()));
        assertTrue(byWorker.get(unrated).get("workerDailyRate").isNull());
    }

    // ── the admin sets the rate ──────────────────────────────────

    @Test
    void anAdminSetsARateFromOneHundredToTwentyThousand() throws Exception {
        Long worker = listing(null);

        for (Object refused : List.of(99.99, 20000.01, 0, -500, 500.123)) {
            assertEquals(HttpStatus.BAD_REQUEST, setRate(worker, admin.token(), refused).getStatusCode(),
                    String.valueOf(refused));
        }
        assertNull(rateOf(worker));
        for (Object accepted : List.of(100, 20000, 650.5)) {
            ResponseEntity<String> set = setRate(worker, admin.token(), accepted);
            assertEquals(HttpStatus.OK, set.getStatusCode(), set.getBody());
            assertEquals(0, new BigDecimal(String.valueOf(accepted)).compareTo(rateOf(worker)));
        }
        // null clears it.
        assertEquals(HttpStatus.OK, setRate(worker, admin.token(), null).getStatusCode());
        assertNull(rateOf(worker));
        assertEquals(HttpStatus.NOT_FOUND, setRate(999_999_999L, admin.token(), 500).getStatusCode());
    }

    @Test
    void nobodyButAnAdminSetsARate() {
        Long worker = listing(new BigDecimal("500"));
        PilotFixtures.TestWorker self = fixtures.worker(null);

        for (String token : List.of(customer.token(), self.token(),
                fixtures.mentor(fixtures.trade().tradeId()).token(), fixtures.assessor().token())) {
            assertEquals(HttpStatus.FORBIDDEN, setRate(worker, token, 9000).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, setRate(self.workerListingId(), token, 9000).getStatusCode());
        }
        assertEquals(HttpStatus.UNAUTHORIZED, setRate(worker, null, 9000).getStatusCode());
        assertEquals(0, new BigDecimal("500").compareTo(rateOf(worker)));
    }

    @Test
    void theListingFormRefusesARateOutOfRange() {
        for (Object rate : List.of(50, 25000)) {
            Map<String, Object> body = new HashMap<>();
            body.put("name", "Range Worker");
            body.put("phone", "8" + digits(9));
            body.put("dailyRate", rate);
            assertEquals(HttpStatus.BAD_REQUEST,
                    send(HttpMethod.POST, "/api/v1/workers", admin.token(), body).getStatusCode(), String.valueOf(rate));
        }
    }

    // ── helpers ──────────────────────────────────────────────────

    private ResponseEntity<String> setRate(Long worker, String token, Object rate) {
        Map<String, Object> body = new HashMap<>();
        body.put("dailyRate", rate);
        return send(HttpMethod.PUT, "/api/v1/workers/" + worker + "/daily-rate", token, body);
    }

    private BigDecimal rateOf(Long worker) {
        return jdbc.queryForObject("SELECT daily_rate FROM workers WHERE id = ?", BigDecimal.class, worker);
    }

    private Long listing(BigDecimal rate) {
        return workerService.create("Priced Worker", "8" + digits(9), digits(6), rate, null).getId();
    }

    private Map<String, Object> booking(Long worker, int days) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customer.customerId());
        body.put("workerId", worker);
        body.put("skillId", skillId);
        body.put("scheduledDate", LocalDate.now(INDIA).plusDays(nextDay).toString());
        nextDay += days;
        body.put("durationDays", days);
        body.put("address", "7 Arera Colony, Bhopal");
        return body;
    }

    private long book(Long worker, int days) throws Exception {
        ResponseEntity<String> created = send(HttpMethod.POST, "/api/v1/bookings", customer.token(),
                booking(worker, days));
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
