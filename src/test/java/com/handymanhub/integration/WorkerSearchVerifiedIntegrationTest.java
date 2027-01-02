package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.service.WorkerService;
import com.handymanhub.marketplace.service.WorkerSkillService;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestCustomer;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Mentor-verified" on a search card: the listing belongs to an onboarded
 * worker with active consent, and mentors approved work of theirs in the
 * skill's trade that counts towards competency, the trade not safety-capped.
 * Only where onboarded workers are listed at all (list-onboarded-workers).
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.marketplace.list-onboarded-workers=true")
class WorkerSearchVerifiedIntegrationTest extends AbstractIntegrationTest {

    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired WorkerService workerService;
    @Autowired WorkerSkillService workerSkillService;
    @Autowired SkillRepository skills;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MediaStore store;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;

    private EvidenceFlows flows;
    private TestCustomer customer;
    private String pincode;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
        customer = fixtures.customer();
        pincode = String.valueOf(ThreadLocalRandom.current().nextInt(200_000, 999_999));
    }

    @Test
    void showsMentorCheckedWorkInTheSkillsTradeAndFiltersAndSortsByIt() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 2, false);
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        Long skillId = skill(trade.tradeId());
        TestWorker checked = onboarded(skillId, "700");
        approve(mentor, submit(checked, task));
        approve(mentor, submit(checked, task));
        decide(mentor, submit(checked, task), "REJECTED");
        TestWorker unchecked = onboarded(skillId, "500");
        Long plain = workerService.create("Plain", phone(), pincode, new BigDecimal("400"), null).getId();
        workerSkillService.assign(plain, skillId, 1);
        String where = "skillId=" + skillId + "&pincode=" + pincode;

        JsonNode page = find(where + "&sort=MOST_VERIFIED");

        assertEquals(List.of(checked.workerListingId()), ids(page).subList(0, 1));
        JsonNode card = page.get("content").get(0);
        assertTrue(card.get("mentorVerified").asBoolean());
        assertEquals(2, card.get("mentorCheckedJobs").asInt());
        // Kept apart from what customers said: no reviews, so no customer rating.
        assertTrue(card.get("averageRating").isNull());
        for (JsonNode other : List.of(page.get("content").get(1), page.get("content").get(2))) {
            assertFalse(other.get("mentorVerified").asBoolean());
            assertTrue(other.get("mentorCheckedJobs").isNull());
        }
        assertEquals(List.of(checked.workerListingId()), ids(find(where + "&verifiedOnly=true")));
        assertEquals(List.of(plain, unchecked.workerListingId(), checked.workerListingId()),
                ids(find(where + "&sort=PRICE_LOW")));
    }

    @Test
    void workInAnotherTradeOrASafetyCappedTradeIsNotVerification() throws Exception {
        TradeRef other = fixtures.trade();
        TaskRef otherTask = fixtures.task(other.tradeId(), 2, false);
        TestStaff otherMentor = fixtures.mentor(other.tradeId());
        TradeRef capped = fixtures.trade();
        TaskRef dangerous = fixtures.task(capped.tradeId(), 3, true);
        TestStaff cappedMentor = fixtures.mentor(capped.tradeId());
        Long cappedSkill = skill(capped.tradeId());
        TestWorker worker = onboarded(cappedSkill, "600");
        approve(otherMentor, submit(worker, otherTask));
        approve(cappedMentor, submit(worker, dangerous), 1);

        JsonNode card = find("skillId=" + cappedSkill + "&pincode=" + pincode).get("content").get(0);

        assertEquals(worker.workerListingId(), card.get("workerId").asLong());
        assertFalse(card.get("mentorVerified").asBoolean());
        assertTrue(ids(find("skillId=" + cappedSkill + "&pincode=" + pincode + "&verifiedOnly=true")).isEmpty());
    }

    @Test
    void anAreaNameMatchesAnOnboardedWorkersDistrict() throws Exception {
        Long skillId = skill(null);
        TestWorker worker = onboarded(skillId, "600");
        String district = "Search District " + letters(8);
        jdbc.update("UPDATE worker_profiles SET district = ? WHERE id = ?", district, worker.workerProfileId());
        Long plain = workerService.create("Plain", phone(), pincode, new BigDecimal("400"), null).getId();
        workerSkillService.assign(plain, skillId, 1);

        assertEquals(List.of(worker.workerListingId()),
                ids(find("skillId=" + skillId + "&area=" + district.toLowerCase().replace(" ", "%20"))));
        assertTrue(ids(find("skillId=" + skillId + "&area=Nowhere%20Town")).isEmpty());
    }

    // ── helpers ──────────────────────────────────────────────────

    private TestWorker onboarded(Long skillId, String rate) {
        TestWorker worker = fixtures.worker(null);
        jdbc.update("UPDATE workers SET pincode = ?, daily_rate = ? WHERE id = ?", pincode, new BigDecimal(rate),
                worker.workerListingId());
        workerSkillService.assign(worker.workerListingId(), skillId, 2);
        return worker;
    }

    private Long skill(Long tradeId) {
        Skill skill = new Skill();
        skill.setName("Verified skill " + UUID.randomUUID());
        skill.setCategory("Test");
        skill.setTradeId(tradeId);
        return skills.save(skill).getId();
    }

    private UUID submit(TestWorker worker, TaskRef task) throws Exception {
        return flows.submit(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private void approve(TestStaff mentor, UUID evidenceId) throws Exception {
        approve(mentor, evidenceId, 4);
    }

    private void approve(TestStaff mentor, UUID evidenceId, int rating) throws Exception {
        flows.assess(mentor.token(), evidenceId, Map.of("decision", "APPROVED", "rating", rating, "confidence", 4))
                .andExpect(status().isCreated());
    }

    private void decide(TestStaff mentor, UUID evidenceId, String decision) throws Exception {
        flows.assess(mentor.token(), evidenceId, Map.of("decision", decision, "confidence", 4, "comment", "redo"))
                .andExpect(status().isCreated());
    }

    private JsonNode find(String query) throws Exception {
        String body = mvc.perform(get(URI.create("/api/v1/workers/find?" + query))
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

    private static String letters(int count) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) out.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
        return out.toString();
    }

    private static String phone() {
        return "6" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }
}
