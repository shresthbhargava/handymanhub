package com.handymanhub.assessment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.AbstractIntegrationTest;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.support.ControllableSampler;
import com.handymanhub.support.EvidenceFlows;
import com.handymanhub.support.MutableClock;
import com.handymanhub.support.PilotFixtures;
import com.handymanhub.support.PilotFixtures.TaskRef;
import com.handymanhub.support.PilotFixtures.TestStaff;
import com.handymanhub.support.PilotFixtures.TestWorker;
import com.handymanhub.support.PilotFixtures.TradeRef;
import com.handymanhub.support.UnusedTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The AssessmentQueries methods behind the weekly operations report. */
@AutoConfigureMockMvc
class AssessmentQueriesReportIntegrationTest extends AbstractIntegrationTest {

    private static final String BACKLOG = "/api/v1/admin/assessment-backlog";

    @Autowired PilotFixtures fixtures;
    @Autowired MediaStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired ControllableSampler sampler;
    @Autowired AssessmentQueries queries;

    private Instant start;
    private TradeRef trade;
    private TaskRef task;

    @BeforeEach
    void setUp() {
        start = UnusedTime.start();
        clock.set(start);
        sampler.set(false);
        trade = fixtures.trade();
        task = fixtures.task(trade.tradeId(), 3, false);
    }

    @Test
    void openAssignmentsCountsOpenAndOverdueAsTheBacklogDoes() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        Instant reportAt = start.plus(Duration.ofDays(10));
        clock.set(reportAt);
        OpenAssignments before = queries.openAssignments();

        clock.set(reportAt.minus(Duration.ofHours(72)).minusSeconds(1));
        submit(worker); // due a second ago: overdue
        clock.set(reportAt.minus(Duration.ofHours(72)));
        submit(worker); // due now: not yet overdue
        clock.set(reportAt.minus(Duration.ofHours(1)));
        submit(worker);
        UUID done = submit(worker);
        approve(mentor, done);
        UUID cancelled = submit(worker);
        jdbc.update("UPDATE assessment_assignments SET status = 'CANCELLED' WHERE evidence_id = ?",
                cancelled.toString());
        clock.set(reportAt);

        OpenAssignments after = queries.openAssignments();
        assertEquals(before.open() + 3, after.open());
        assertEquals(before.overdue() + 1, after.overdue());

        JsonNode open = backlog().get("open");
        long overdueInBacklog = 0;
        for (JsonNode row : open) {
            overdueInBacklog += row.get("overdue").asBoolean() ? 1 : 0;
        }
        assertEquals(new OpenAssignments(open.size(), overdueInBacklog), after);
    }

    @Test
    void singleRaterItemsAreTheBacklogsSingleRaterItems() throws Exception {
        TestStaff supervisor = fixtures.mentor(trade.tradeId());
        fixtures.mentor(trade.tradeId());
        long before = queries.singleRaterItemCount();

        submit(fixtures.worker(null)); // one rater
        submit(fixtures.worker(supervisor.mentorProfileId())); // supervisor and a second rater

        assertEquals(before + 1, queries.singleRaterItemCount());
        assertEquals(backlog().get("singleRater").size(), queries.singleRaterItemCount());
    }

    @Test
    void assessmentsBetweenHasEachAssessmentInTheWindowWithItsAssignmentTime() throws Exception {
        TestStaff mentor = fixtures.mentor(trade.tradeId());
        TestWorker worker = fixtures.worker(null);
        Instant from = start.plus(Duration.ofDays(1));
        Instant to = start.plus(Duration.ofDays(8));
        Instant later = from.plus(Duration.ofHours(1));

        UUID before = submit(worker);
        UUID first = submit(worker);
        clock.set(later);
        UUID inside = submit(worker);
        UUID after = submit(worker);

        clock.set(from.minus(1, ChronoUnit.MICROS));
        approve(mentor, before);
        clock.set(from);
        long firstId = approve(mentor, first);
        clock.set(from.plus(Duration.ofHours(3)));
        revise(mentor, first, firstId);
        clock.set(to.minus(1, ChronoUnit.MICROS));
        approve(mentor, inside);
        clock.set(to);
        approve(mentor, after);

        assertEquals(List.of(
                        new AssessmentTiming(mentor.mentorProfileId(), start, from, false),
                        new AssessmentTiming(mentor.mentorProfileId(), start, from.plus(Duration.ofHours(3)), true),
                        new AssessmentTiming(mentor.mentorProfileId(), later, to.minus(1, ChronoUnit.MICROS),
                                false)),
                queries.assessmentsBetween(from, to));
    }

    private UUID submit(TestWorker worker) throws Exception {
        return flows().submit(worker.token(), null, task.taskId(), "2001-02-03T04:05:06Z");
    }

    private long approve(TestStaff mentor, UUID evidenceId) throws Exception {
        return assess(mentor, evidenceId, null);
    }

    private void revise(TestStaff mentor, UUID evidenceId, long supersedesId) throws Exception {
        assess(mentor, evidenceId, supersedesId);
    }

    private long assess(TestStaff mentor, UUID evidenceId, Long supersedesId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("decision", "APPROVED");
        body.put("rating", 4);
        body.put("confidence", 3);
        body.put("supersedesId", supersedesId);
        String response = flows().assess(mentor.token(), evidenceId, body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private JsonNode backlog() throws Exception {
        return json.readTree(mvc.perform(get(BACKLOG).header("Authorization", "Bearer " + fixtures.admin().token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private EvidenceFlows flows() {
        return new EvidenceFlows(mvc, json, store);
    }
}
