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
import com.handymanhub.support.PilotFixtures.TestWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/v1/workers/find: the customer's find-workers search. Every filter
 * and sort runs on the server, a page is 20 rows, and bad input is a 400.
 * Each test has its own skill and PIN code, so the shared database's other
 * rows never match. Mentor verification is in WorkerSearchVerifiedIntegrationTest.
 */
@AutoConfigureMockMvc
class WorkerSearchIntegrationTest extends AbstractIntegrationTest {

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired SkillRepository skills;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private TestCustomer customer;
    private Long skillId;
    private String pincode;

    @BeforeEach
    void setUp() {
        customer = fixtures.customer();
        skillId = newSkill();
        pincode = newPincode();
    }

    @Test
    void findsAvailableWorkersOfTheTradeInThePincode() throws Exception {
        Long listed = worker("Asha", pincode, "600", skillId);
        worker("Elsewhere", newPincode(), "600", skillId);
        worker("Other trade", pincode, "600", newSkill());
        Long away = worker("Away", pincode, "600", skillId);
        workerService.toggleAvailability(away);

        JsonNode page = find("skillId=" + skillId + "&pincode=" + pincode);

        assertEquals(List.of(listed), ids(page));
        JsonNode card = page.get("content").get(0);
        assertEquals("Asha", card.get("workerName").asText());
        assertEquals(skillId, card.get("skillId").asLong());
        assertEquals(pincode, card.get("pincode").asText());
        assertEquals(0, new BigDecimal("600").compareTo(card.get("dailyRate").decimalValue()));
        assertTrue(card.get("averageRating").isNull());
        assertEquals(0, card.get("totalReviews").asInt());
        assertFalse(card.get("mentorVerified").asBoolean());
        assertTrue(card.get("mentorCheckedJobs").isNull());
        assertEquals(20, page.get("pageSize").asInt());
    }

    @Test
    void theTradeIsOptional() throws Exception {
        Long one = worker("One", pincode, "600", skillId);
        Long two = worker("Two", pincode, "600", newSkill());

        assertEquals(List.of(one, two), ids(find("pincode=" + pincode + "&sort=PRICE_LOW")));
    }

    @Test
    void aShortNumberInAreaMatchesPincodesThatStartWithIt() throws Exception {
        String prefix = pincode.substring(0, 4);
        Long same = worker("Same", pincode, "600", skillId);
        Long near = worker("Near", prefix + (pincode.endsWith("99") ? "98" : "99"), "700", skillId);
        worker("Far", otherPrefix(prefix) + "00", "600", skillId);

        List<Long> found = ids(find("skillId=" + skillId + "&area=" + prefix + "&sort=PRICE_LOW"));

        assertTrue(found.containsAll(List.of(same, near)), found.toString());
        assertEquals(2, found.size(), found.toString());
    }

    @Test
    void filtersByTheDailyRateRangeAndLeavesOutWorkersWithNoRate() throws Exception {
        worker("Cheap", pincode, "300", skillId);
        Long mid = worker("Mid", pincode, "600", skillId);
        Long edge = worker("Edge", pincode, "800", skillId);
        worker("Dear", pincode, "1200", skillId);
        worker("Unset", pincode, null, skillId);

        assertEquals(List.of(mid, edge),
                ids(find("skillId=" + skillId + "&pincode=" + pincode + "&minRate=500&maxRate=800&sort=PRICE_LOW")));
        assertEquals(4, ids(find("skillId=" + skillId + "&pincode=" + pincode + "&minRate=1")).size());
    }

    @Test
    void filtersByTheMinimumCustomerRating() throws Exception {
        Long five = worker("Five", pincode, "600", skillId);
        review(five, 5);
        review(five, 4);
        Long three = worker("Three", pincode, "600", skillId);
        review(three, 3);
        Long low = worker("Low", pincode, "600", skillId);
        review(low, 2);
        worker("Unrated", pincode, "600", skillId);

        assertEquals(List.of(five), ids(find("skillId=" + skillId + "&pincode=" + pincode + "&minRating=4")));
        assertEquals(List.of(five, three), ids(find("skillId=" + skillId + "&pincode=" + pincode + "&minRating=3")));
        JsonNode card = find("skillId=" + skillId + "&pincode=" + pincode + "&minRating=4").get("content").get(0);
        assertEquals(4.5, card.get("averageRating").asDouble());
        assertEquals(2, card.get("totalReviews").asInt());
    }

    @Test
    void sortsByRatingOrPriceWithTheUnknownLast() throws Exception {
        Long unrated = worker("Unrated", pincode, "400", skillId);
        Long good = worker("Good", pincode, null, skillId);
        review(good, 5);
        Long fair = worker("Fair", pincode, "900", skillId);
        review(fair, 3);
        Long okay = worker("Okay", pincode, "600", skillId);
        review(okay, 4);
        String where = "skillId=" + skillId + "&pincode=" + pincode;

        assertEquals(List.of(good, okay, fair, unrated), ids(find(where)));
        assertEquals(List.of(good, okay, fair, unrated), ids(find(where + "&sort=BEST_RATED")));
        assertEquals(List.of(unrated, okay, fair, good), ids(find(where + "&sort=PRICE_LOW")));
        assertEquals(List.of(fair, okay, unrated, good), ids(find(where + "&sort=PRICE_HIGH")));
        // No listing here is mentor-verified: then the best rated come first.
        assertEquals(List.of(good, okay, fair, unrated), ids(find(where + "&sort=MOST_VERIFIED")));
    }

    @Test
    void pagesHoldTwentyRows() throws Exception {
        List<Long> all = new ArrayList<>();
        for (int i = 0; i < 23; i++) {
            all.add(worker("Worker " + i, pincode, String.valueOf(1000 + i), skillId));
        }
        String where = "skillId=" + skillId + "&pincode=" + pincode + "&sort=PRICE_LOW";

        JsonNode first = find(where);
        JsonNode second = find(where + "&page=1");

        assertEquals(all.subList(0, 20), ids(first));
        assertEquals(23, first.get("totalElements").asInt());
        assertEquals(2, first.get("totalPages").asInt());
        assertFalse(first.get("last").asBoolean());
        assertEquals(all.subList(20, 23), ids(second));
        assertTrue(second.get("last").asBoolean());
        assertTrue(ids(find(where + "&page=5")).isEmpty());
    }

    @Test
    void leavesOutAPilotParticipantsPrivateListing() throws Exception {
        TestWorker pilot = fixtures.worker(null);
        jdbc.update("UPDATE workers SET pincode = ? WHERE id = ?", pincode, pilot.workerListingId());
        workerSkillService.assign(pilot.workerListingId(), skillId, 2);
        Long listed = worker("Listed", pincode, "600", skillId);

        assertEquals(List.of(listed), ids(find("skillId=" + skillId + "&pincode=" + pincode)));
    }

    @Test
    void refusesBadInput() throws Exception {
        String where = "skillId=" + skillId + "&pincode=" + pincode;
        for (String bad : List.of(
                where + "&minRate=900&maxRate=500",
                where + "&minRate=-1",
                where + "&maxRate=20001",
                where + "&minRating=6",
                where + "&minRating=0",
                where + "&sort=CHEAPEST",
                where + "&page=-1",
                where + "&minRate=abc",
                "skillId=" + skillId + "&pincode=12345",
                "skillId=" + skillId + "&pincode=" + pincode + "&area=Arera",
                "skillId=" + skillId + "&area=a",
                "skillId=" + skillId + "&area=" + "x".repeat(61),
                "skillId=" + skillId + "&area=%25%25",
                "skillId=" + skillId + "&area=1")) {
            mvc.perform(get("/api/v1/workers/find?" + bad).header("Authorization", "Bearer " + customer.token()))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void anUnknownTradeFindsNoOne() throws Exception {
        worker("Asha", pincode, "600", skillId);

        JsonNode page = find("skillId=999999999&pincode=" + pincode);

        assertTrue(ids(page).isEmpty());
        assertEquals(0, page.get("totalElements").asInt());
    }

    // ── helpers ──────────────────────────────────────────────────

    private JsonNode find(String query) throws Exception {
        String body = mvc.perform(get("/api/v1/workers/find?" + query)
                        .header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.get("content").forEach(card -> ids.add(card.get("workerId").asLong()));
        return ids;
    }

    private Long worker(String name, String pin, String rate, Long skill) {
        Long id = workerService.create(name, phone(), pin, rate == null ? null : new BigDecimal(rate), null).getId();
        workerSkillService.assign(id, skill, 2);
        return id;
    }

    // A completed booking and its review, written straight to the tables.
    private void review(Long workerId, int rating) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement insert = connection.prepareStatement("INSERT INTO bookings (customer_id, worker_id, "
                    + "skill_id, scheduled_date, duration_days, status) VALUES (?, ?, ?, ?, 1, 'COMPLETED')",
                    Statement.RETURN_GENERATED_KEYS);
            insert.setLong(1, customer.customerId());
            insert.setLong(2, workerId);
            insert.setLong(3, skillId);
            insert.setDate(4, Date.valueOf(LocalDate.now().minusDays(1)));
            return insert;
        }, key);
        Long bookingId = ((Number) key.getKeys().get("ID")).longValue();
        jdbc.update("INSERT INTO reviews (booking_id, customer_id, worker_id, rating) VALUES (?, ?, ?, ?)",
                bookingId, customer.customerId(), workerId, rating);
    }

    private Long newSkill() {
        Skill skill = new Skill();
        skill.setName("Search skill " + UUID.randomUUID());
        skill.setCategory("Test");
        return skills.save(skill).getId();
    }

    private static String newPincode() {
        return String.valueOf(ThreadLocalRandom.current().nextInt(200_000, 999_999));
    }

    private static String otherPrefix(String prefix) {
        int next = (Integer.parseInt(prefix) + 1) % 10_000;
        return String.format("%04d", Math.max(next, 2000));
    }

    private static String phone() {
        return "6" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }
}
