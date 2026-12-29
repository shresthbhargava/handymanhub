package com.handymanhub.integration;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 * The report is global: it reads every submitted item in the shared test
 * database. Each test's mentors and worker are new, so assertions are about
 * their rows.
 *
 * Scenario: a trade with two mentors; every item is sampled for a second
 * rater, so both rate it. On 5 items m1 rates 5 and m2 rates 3:
 *   m1 → worker: 5 items, excess 2 each, mean 2.0000 (flagged)
 *   m2 → worker: mean -2 (not flagged)
 */
@AutoConfigureMockMvc
class CollusionReportIntegrationTest extends AbstractIntegrationTest {

    private static final String REPORT = "/api/v1/admin/collusion-report";
    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired BiasModelService biasModels;
    @Autowired JdbcTemplate jdbc;

    private EvidenceFlows flows;
    private TestStaff admin;

    private record Scenario(TestWorker worker, TestStaff m1, TestStaff m2, TaskRef task,
                            String m1Name, String workerName) {}

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
        admin = fixtures.admin();
    }

    /** m1 rates 5 and m2 rates 3 on each item: m1's excess is 2. */
    private Scenario scenario(int items) throws Exception {
        return scenario(items, 3);
    }

    private Scenario scenario(int items, int m2Rating) throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        TestStaff m1 = fixtures.mentor(trade.tradeId());
        TestStaff m2 = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        // Names of their own, so that a lookup of the wrong profile shows.
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String m1Name = "Mentor One " + suffix;
        String workerName = "Worker " + suffix;
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", m1Name, m1.userId());
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", "Mentor Two " + suffix, m2.userId());
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", workerName, worker.userId());
        Scenario s = new Scenario(worker, m1, m2, task, m1Name, workerName);
        coRate(s, items, m2Rating);
        return s;
    }

    private void coRate(Scenario s, int items, int m2Rating) throws Exception {
        sampler.set(true);
        for (int i = 0; i < items; i++) {
            UUID item = flows.submit(s.worker().token(), null, s.task().taskId(), DEVICE_TIME);
            approve(s.m1(), item, 5);
            approve(s.m2(), item, m2Rating);
        }
        sampler.set(false);
    }

    @Test
    void aMentorWhoseRatingsExceedTheOthersOnFiveItemsIsListedWithNames() throws Exception {
        Scenario s = scenario(5);

        JsonNode report = report();

        JsonNode row = row(report, s.m1(), s.worker());
        assertNotNull(row, "m1 → worker is flagged");
        assertEquals(List.of("mentorProfileId", "mentorName", "workerProfileId", "workerName", "items",
                "meanExcess"), fieldNames(row));
        assertEquals(s.m1Name(), row.get("mentorName").asText());
        assertEquals(s.workerName(), row.get("workerName").asText());
        assertEquals(5, row.get("items").asInt());
        assertEquals(new BigDecimal("2.0000"), row.get("meanExcess").decimalValue());
        assertNull(row(report, s.m2(), s.worker()), "the lower rater is not flagged");
    }

    @Test
    void fourItemsAreNotEnough() throws Exception {
        Scenario s = scenario(4);

        assertNull(row(report(), s.m1(), s.worker()));

        coRate(s, 1, 3);
        assertNotNull(row(report(), s.m1(), s.worker()));
    }

    // The excess-3 pair is created second, so its mentor has the higher id: without
    // the sort by excess, the mentor-id order would list it after the excess-2 pair.
    @Test
    void theRowsAreSortedByExcessDescending() throws Exception {
        Scenario two = scenario(5, 3);
        Scenario three = scenario(5, 2);
        assertTrue(three.m1().mentorProfileId() > two.m1().mentorProfileId());

        JsonNode report = report();

        assertEquals(new BigDecimal("3.0000"), row(report, three.m1(), three.worker()).get("meanExcess").decimalValue());
        assertTrue(index(report, three) < index(report, two), "excess 3 before excess 2");
        List<BigDecimal> excesses = new ArrayList<>();
        report.forEach(row -> excesses.add(row.get("meanExcess").decimalValue()));
        for (int i = 1; i < excesses.size(); i++) {
            assertTrue(excesses.get(i - 1).compareTo(excesses.get(i)) >= 0, excesses.toString());
        }
    }

    private static int index(JsonNode report, Scenario s) {
        for (int i = 0; i < report.size(); i++) {
            JsonNode row = report.get(i);
            if (row.get("mentorProfileId").asLong() == s.m1().mentorProfileId()
                    && row.get("workerProfileId").asLong() == s.worker().workerProfileId()) {
                return i;
            }
        }
        throw new AssertionError("no row for mentor " + s.m1().mentorProfileId());
    }

    // A bias model of m1 alone (leniency 2, n 5, shrunk 2 * 5/10 = 1) would correct
    // both ratings to 4 and hide the excess; the report reads the raw ratings.
    @Test
    void theReportUsesRawRatingsEvenWhenABiasModelExists() throws Exception {
        Scenario s = scenario(5);
        biasModels.recompute(AuditActor.system());
        assertEquals(new BigDecimal("1.0000"), biasModels.current().shrunk(s.m1().mentorProfileId()));

        JsonNode row = row(report(), s.m1(), s.worker());

        assertNotNull(row);
        assertEquals(new BigDecimal("2.0000"), row.get("meanExcess").decimalValue());
    }

    // A withdrawn worker's items are WITHDRAWN, not SUBMITTED, so they drop out.
    @Test
    void aWithdrawnWorkerDropsOut() throws Exception {
        Scenario s = scenario(5);
        assertNotNull(row(report(), s.m1(), s.worker()));

        mvc.perform(post("/api/v1/admin/workers/" + s.worker().workerProfileId() + "/consent-withdrawal")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().is2xxSuccessful());

        JsonNode report = report();
        for (JsonNode row : report) {
            assertNotEquals(s.worker().workerProfileId(), row.get("workerProfileId").asLong());
        }
    }

    @Test
    void onlyAnAdminCanSeeTheReport() throws Exception {
        Scenario s = scenario(5);

        for (String token : List.of(s.worker().token(), s.m1().token(), fixtures.assessor().token(),
                fixtures.customer().token())) {
            mvc.perform(get(REPORT).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        }
        mvc.perform(get(REPORT)).andExpect(status().isUnauthorized());
    }

    private void approve(TestStaff mentor, UUID evidenceId, int rating) throws Exception {
        flows.assess(mentor.token(), evidenceId, Map.of("decision", "APPROVED", "rating", rating, "confidence", 5))
                .andExpect(status().isCreated());
    }

    private JsonNode report() throws Exception {
        return read(mvc.perform(get(REPORT).header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk()));
    }

    // Decimals as written, so that 2.0000 stays 2.0000.
    private JsonNode read(ResultActions result) throws Exception {
        return json.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))
                .readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static JsonNode row(JsonNode report, TestStaff mentor, TestWorker worker) {
        assertTrue(report.isArray());
        for (JsonNode row : report) {
            if (row.get("mentorProfileId").asLong() == mentor.mentorProfileId()
                    && row.get("workerProfileId").asLong() == worker.workerProfileId()) {
                return row;
            }
        }
        return null;
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
