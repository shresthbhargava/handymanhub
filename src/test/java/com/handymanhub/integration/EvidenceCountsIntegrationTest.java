package com.handymanhub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.TradeCompetency;
import com.handymanhub.scoring.TradeEvidenceCount;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Competency.evidenceCounts: what the passport shows. Items are exactly those
// VciCalculator counts (TradeCompetency.evidenceCount); mentors are the distinct
// live, non-cancelled raters of those items.
@AutoConfigureMockMvc
class EvidenceCountsIntegrationTest extends AbstractIntegrationTest {

    private static final String DEVICE_TIME = "2001-02-03T04:05:06Z";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired Competency competency;

    private EvidenceFlows flows;

    @BeforeEach
    void setUp() {
        clock.set(Instant.now().truncatedTo(ChronoUnit.MICROS));
        sampler.set(false);
        flows = new EvidenceFlows(mvc, json, store);
    }

    @Test
    void countsOnlyItemsThatCountAndTheirLiveRaters() throws Exception {
        TradeRef trade = fixtures.trade();
        TaskRef task = fixtures.task(trade.tradeId(), 3, false);
        // The only mentor of the trade when the items are submitted, so every
        // item's primary rater.
        TestStaff first = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);

        UUID approved = submit(worker, task);
        approve(first, approved, 4);
        UUID rejected = submit(worker, task);
        decide(first, rejected, "REJECTED");
        UUID needsMore = submit(worker, task);
        decide(first, needsMore, "NEEDS_MORE");
        UUID withdrawn = submit(worker, task);
        approve(first, withdrawn, 5);
        jdbc.update("UPDATE evidence SET status = 'WITHDRAWN' WHERE id = ?", withdrawn.toString());
        // Approved, then the same mentor changed their mind.
        UUID revised = submit(worker, task);
        Long superseded = approve(first, revised, 5);
        flows.assess(first.token(), revised, Map.of("decision", "REJECTED", "confidence", 4,
                "comment", "looked again", "supersedesId", superseded)).andExpect(status().isCreated());
        // ...and the other way round: rejected, then approved. It counts.
        UUID revisedUp = submit(worker, task);
        Long rejectedFirst = decide(first, revisedUp, "REJECTED");
        flows.assess(first.token(), revisedUp, Map.of("decision", "APPROVED", "rating", 4, "confidence", 4,
                "supersedesId", rejectedFirst)).andExpect(status().isCreated());

        // A second rater who approved: a second mentor.
        TestStaff second = fixtures.mentor(trade.tradeId());
        UUID twoRaters = submit(worker, task);
        approve(first, twoRaters, 4);
        assign(second, twoRaters);
        approve(second, twoRaters, 3);
        // A rater whose assignment was cancelled after they approved: the item
        // still counts (the first mentor approved it), the rater does not.
        TestStaff cancelled = fixtures.mentor(trade.tradeId());
        UUID cancelledRater = submit(worker, task);
        approve(first, cancelledRater, 4);
        assign(cancelled, cancelledRater);
        approve(cancelled, cancelledRater, 4);
        jdbc.update("UPDATE assessment_assignments SET status = 'CANCELLED' WHERE evidence_id = ? "
                + "AND mentor_profile_id = ?", cancelledRater.toString(), cancelled.mentorProfileId());

        Map<String, TradeEvidenceCount> counts = byCode(competency.evidenceCounts(worker.workerProfileId()));

        TradeEvidenceCount count = counts.get(trade.code());
        assertEquals(trade.tradeId(), count.tradeId());
        // approved, revisedUp, twoRaters, cancelledRater
        assertEquals(4, count.items());
        assertEquals(2, count.mentors());
        assertFalse(count.safetyCapped());
        TradeCompetency scored = competency.forWorker(worker.workerProfileId()).get(0);
        assertEquals(scored.evidenceCount(), count.items());
    }

    @Test
    void reportsTheSafetyCapAndTradesWithNothingCounted() throws Exception {
        TestWorker worker = fixtures.worker(null);
        TradeRef capped = fixtures.trade();
        TaskRef dangerous = fixtures.task(capped.tradeId(), 3, true);
        TestStaff cappedMentor = fixtures.mentor(capped.tradeId());
        approve(cappedMentor, submit(worker, dangerous), 1);
        TradeRef nothing = fixtures.trade();
        TaskRef plain = fixtures.task(nothing.tradeId(), 2, false);
        TestStaff nothingMentor = fixtures.mentor(nothing.tradeId());
        decide(nothingMentor, submit(worker, plain), "REJECTED");

        Map<String, TradeEvidenceCount> counts = byCode(competency.evidenceCounts(worker.workerProfileId()));

        assertEquals(2, counts.size());
        assertTrue(counts.get(capped.code()).safetyCapped());
        assertEquals(1, counts.get(capped.code()).items());
        assertEquals(1, counts.get(capped.code()).mentors());
        assertEquals(0, counts.get(nothing.code()).items());
        assertEquals(0, counts.get(nothing.code()).mentors());
        assertFalse(counts.get(nothing.code()).safetyCapped());
        // Sorted by trade code, as forWorker is.
        assertEquals(competency.forWorker(worker.workerProfileId()).stream().map(TradeCompetency::tradeCode).toList(),
                competency.evidenceCounts(worker.workerProfileId()).stream().map(TradeEvidenceCount::tradeCode).toList());
    }

    private UUID submit(TestWorker worker, TaskRef task) throws Exception {
        return flows.submit(worker.token(), null, task.taskId(), DEVICE_TIME);
    }

    private void assign(TestStaff mentor, UUID evidenceId) {
        jdbc.update("INSERT INTO assessment_assignments (evidence_id, mentor_profile_id, assigned_at, due_at, "
                        + "reason, status) VALUES (?, ?, ?, ?, 'SECOND_RATER', 'OPEN')",
                evidenceId.toString(), mentor.mentorProfileId(), Timestamp.from(clock.instant()),
                Timestamp.from(clock.instant().plus(3, ChronoUnit.DAYS)));
    }

    private Long approve(TestStaff mentor, UUID evidenceId, int rating) throws Exception {
        return id(flows.assess(mentor.token(), evidenceId,
                Map.of("decision", "APPROVED", "rating", rating, "confidence", 4)));
    }

    private Long decide(TestStaff mentor, UUID evidenceId, String decision) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("decision", decision, "confidence", 4, "comment", "redo"));
        return id(flows.assess(mentor.token(), evidenceId, body));
    }

    private Long id(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        JsonNode body = json.readTree(result.andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString());
        return body.get("id").asLong();
    }

    private static Map<String, TradeEvidenceCount> byCode(List<TradeEvidenceCount> counts) {
        return counts.stream().collect(Collectors.toMap(TradeEvidenceCount::tradeCode, Function.identity()));
    }
}
